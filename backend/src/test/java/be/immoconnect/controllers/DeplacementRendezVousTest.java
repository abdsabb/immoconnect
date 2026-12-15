package be.immoconnect.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import be.immoconnect.TestcontainersConfiguration;
import be.immoconnect.paiement.PasserelleSimulee;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** RA18 : le membre ou l'agent déplace une visite ; l'ancien créneau redevient libre, l'état et le paiement ne changent pas. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class DeplacementRendezVousTest {

    /** Agent dont aucun autre test ne réserve les créneaux. */
    private static final int AGENT = 105;
    private static final ZoneId BRUXELLES = ZoneId.of("Europe/Brussels");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private int bien;
    private String agent;

    @BeforeEach
    void choisirLeBienEtLAgent() throws Exception {
        bien = jdbc.queryForObject("SELECT MIN(id) FROM bien WHERE agent_id = ? AND statut = 'disponible'", Integer.class, AGENT);
        agent = connecter(AGENT);
    }

    @Test
    void leMembreDeplaceSaVisiteEtLAncienCreneauRedevientLibre() throws Exception {
        String membre = connecter(20);
        List<String> libres = creneaux(membre, "standard");
        String ancien = libres.get(0);
        String nouveau = libres.get(1);
        int id = reserver(membre, ancien);

        assertThat(creneauxPourDeplacer(membre, id)).contains(nouveau).doesNotContain(ancien);
        deplacer(membre, id, nouveau).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.dateHeure").value(nouveau))
                .andExpect(jsonPath("$.statut").value("demande"));

        assertThat(creneaux(membre, "standard")).contains(ancien).doesNotContain(nouveau);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_audit WHERE action = 'deplacement_rdv' AND entite = ?",
                Integer.class, "rendez_vous#" + id)).isEqualTo(1);
        // L'ancien créneau est vraiment libre : un autre membre le réserve
        reserver(connecter(21), ancien);
    }

    @Test
    void lAgentDeplaceUneVisiteConfirmeeQuiResteConfirmee() throws Exception {
        String membre = connecter(22);
        int id = reserver(membre, creneaux(membre, "standard").get(0));
        mvc.perform(patch("/api/v1/rendez-vous/" + id + "/confirmer").header("Authorization", "Bearer " + agent))
                .andExpect(status().isOk());

        String nouveau = creneauxPourDeplacer(agent, id).get(0);
        deplacer(agent, id, nouveau).andExpect(status().isOk())
                .andExpect(jsonPath("$.dateHeure").value(nouveau))
                .andExpect(jsonPath("$.statut").value("confirme"))
                .andExpect(jsonPath("$.membre").isNotEmpty());
    }

    @Test
    void uneAutrePersonneNeDeplacePasLaVisite() throws Exception {
        String membre = connecter(23);
        List<String> libres = creneaux(membre, "standard");
        int id = reserver(membre, libres.get(0));

        for (int intrus : new int[] {24, 102}) {
            String jeton = connecter(intrus);
            deplacer(jeton, id, libres.get(1)).andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/rendez-vous/" + id + "/creneaux").header("Authorization", "Bearer " + jeton))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(patch("/api/v1/rendez-vous/" + id + "/deplacer").contentType(MediaType.APPLICATION_JSON)
                .content("{\"dateHeure\":\"" + libres.get(1) + "\"}")).andExpect(status().isUnauthorized());
        deplacer(membre, 999999, libres.get(1)).andExpect(status().isNotFound());
        assertThat(dateDe(id)).isEqualTo(LocalDateTime.parse(libres.get(0)));
    }

    @Test
    void leNouveauCreneauSuitLesReglesDUneReservation() throws Exception {
        String membre = connecter(25);
        List<String> libres = creneaux(membre, "standard");
        int id = reserver(membre, libres.get(0));
        reserver(connecter(26), libres.get(1));

        // Déjà pris par un autre membre
        deplacer(membre, id, libres.get(1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://www.immoconnect.be/erreurs/creneau-indisponible"));
        // Hors des plages de l'agent, créneau premium, date inchangée
        for (String refuse : List.of(libres.get(2).substring(0, 11) + "12:17:00", creneaux(membre, "premium").get(0), libres.get(0))) {
            deplacer(membre, id, refuse).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.champs.dateHeure").isNotEmpty());
        }
        mvc.perform(patch("/api/v1/rendez-vous/" + id + "/deplacer").header("Authorization", "Bearer " + membre)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnprocessableContent());
        assertThat(dateDe(id)).isEqualTo(LocalDateTime.parse(libres.get(0)));
    }

    @Test
    void uneVisiteAnnuleeOuPasseeNeSeDeplacePlus() throws Exception {
        String membre = connecter(27);
        List<String> libres = creneaux(membre, "standard");
        int annulee = reserver(membre, libres.get(0));
        mvc.perform(patch("/api/v1/rendez-vous/" + annulee + "/annuler").header("Authorization", "Bearer " + membre))
                .andExpect(status().isOk());
        deplacer(membre, annulee, libres.get(1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://www.immoconnect.be/erreurs/conflit-etat"));

        int passee = reserver(membre, libres.get(0));
        jdbc.update("UPDATE rendez_vous SET date_heure = '2026-01-13 10:00:00' WHERE id = ?", passee);
        deplacer(agent, passee, libres.get(1)).andExpect(status().isConflict());
    }

    /** Le paiement suit la visite : ni nouveau débit, ni remboursement. */
    @Test
    void uneVisitePayeeSeDeplaceVersUnAutreCreneauPremiumSansRepayer() throws Exception {
        String membre = connecter(28);
        int id = reserverPremium(membre);

        List<String> possibles = creneauxPourDeplacer(membre, id);
        assertThat(possibles).isNotEmpty().isSubsetOf(creneaux(membre, "premium", 30));
        deplacer(membre, id, possibles.get(0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("premium"))
                .andExpect(jsonPath("$.statut").value("confirme"))
                .andExpect(jsonPath("$.paiement.statut").value("reussi"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM paiement WHERE rendez_vous_id = ?", Integer.class, id)).isEqualTo(1);
    }

    /** Sans cette règle, il suffirait de repousser la visite puis de l'annuler pour être remboursé malgré RA14. */
    @Test
    void moinsDe24HeuresAvantUneVisitePayeeSeulLAgentLaDeplace() throws Exception {
        String membre = connecter(29);
        int id = reserverPremium(membre);
        String nouveau = creneauxPourDeplacer(agent, id).get(0);
        jdbc.update("UPDATE rendez_vous SET date_heure = ? WHERE id = ?",
                LocalDateTime.now(BRUXELLES).plusHours(2).withSecond(0).withNano(0), id);

        deplacer(membre, id, nouveau).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://www.immoconnect.be/erreurs/conflit-etat"));
        deplacer(agent, id, nouveau).andExpect(status().isOk()).andExpect(jsonPath("$.paiement.statut").value("reussi"));
    }

    /** Trois visites déplacées et trois réservations visent le même créneau au même instant : une seule l'obtient. */
    @Test
    void surUnMemeCreneauUnSeulDeplacementOuReservationAboutit() throws Exception {
        List<String> libres = creneaux(connecter(30), "standard");
        String vise = libres.get(5);
        CountDownLatch depart = new CountDownLatch(1);
        List<Future<Integer>> reponses = new ArrayList<>();
        try (ExecutorService fils = Executors.newFixedThreadPool(6)) {
            for (int i = 0; i < 3; i++) {
                String proprietaire = connecter(30 + i);
                int id = reserver(proprietaire, libres.get(i));
                reponses.add(fils.submit(() -> {
                    depart.await();
                    return deplacer(proprietaire, id, vise).andReturn().getResponse().getStatus();
                }));
                String nouveauVenu = connecter(33 + i);
                reponses.add(fils.submit(() -> {
                    depart.await();
                    return demander(nouveauVenu, vise, null).andReturn().getResponse().getStatus();
                }));
            }
            depart.countDown();
        }
        List<Integer> statuts = new ArrayList<>();
        for (Future<Integer> reponse : reponses) {
            statuts.add(reponse.get());
        }
        assertThat(statuts).filteredOn(statut -> statut == 200 || statut == 201).hasSize(1);
        assertThat(statuts).filteredOn(statut -> statut == 409).hasSize(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rendez_vous WHERE agent_id = ? AND date_heure = ? "
                + "AND statut IN ('demande', 'confirme')", Integer.class, AGENT, vise.replace('T', ' '))).isEqualTo(1);
    }

    private ResultActions deplacer(String jeton, int id, String dateHeure) throws Exception {
        return mvc.perform(patch("/api/v1/rendez-vous/" + id + "/deplacer").header("Authorization", "Bearer " + jeton)
                .contentType(MediaType.APPLICATION_JSON).content("{\"dateHeure\":\"" + dateHeure + "\"}"));
    }

    private List<String> creneauxPourDeplacer(String jeton, int id) throws Exception {
        return corps(mvc.perform(get("/api/v1/rendez-vous/" + id + "/creneaux").header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk())).valueStream().map(c -> c.get("dateHeure").asString()).toList();
    }

    private int reserver(String jeton, String dateHeure) throws Exception {
        return corps(demander(jeton, dateHeure, null).andExpect(status().isCreated())).get("id").asInt();
    }

    private ResultActions demander(String jeton, String dateHeure, String paymentIntentId) throws Exception {
        return mvc.perform(post("/api/v1/rendez-vous").header("Authorization", "Bearer " + jeton).contentType(MediaType.APPLICATION_JSON)
                .content("{\"bienId\":" + bien + ",\"dateHeure\":\"" + dateHeure + "\""
                        + (paymentIntentId == null ? "" : ",\"paymentIntentId\":\"" + paymentIntentId + "\"") + "}"));
    }

    /** Une visite payée à plus de 24 heures : le membre peut encore la déplacer, quelle que soit l'heure du test. */
    private int reserverPremium(String jeton) throws Exception {
        LocalDateTime limite = LocalDateTime.now(BRUXELLES).plusHours(25);
        String creneau = creneaux(jeton, "premium").stream()
                .filter(c -> LocalDateTime.parse(c).isAfter(limite)).findFirst().orElseThrow();
        JsonNode intention = corps(mvc.perform(post("/api/v1/paiements/intent").header("Authorization", "Bearer " + jeton)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bienId\":" + bien + ",\"dateHeure\":\"" + creneau + "\"}"))
                .andExpect(status().isCreated()));
        String reference = intention.get("paymentIntentId").asString();
        mvc.perform(post("/api/v1/paiements/simulation/" + reference + "/payer").header("Authorization", "Bearer " + jeton)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientSecret\":\"" + intention.get("clientSecret").asString()
                                + "\",\"numeroCarte\":\"" + PasserelleSimulee.CARTE_ACCEPTEE + "\"}"))
                .andExpect(status().isNoContent());
        return corps(demander(jeton, creneau, reference).andExpect(status().isCreated())).get("id").asInt();
    }

    private List<String> creneaux(String jeton, String type) throws Exception {
        return creneaux(jeton, type, 14);
    }

    private List<String> creneaux(String jeton, String type, int jours) throws Exception {
        LocalDate debut = LocalDate.now(BRUXELLES);
        return corps(mvc.perform(get("/api/v1/biens/" + bien + "/creneaux?du=" + debut + "&au=" + debut.plusDays(jours))
                        .header("Authorization", "Bearer " + jeton))
                .andExpect(status().isOk())).valueStream()
                .filter(c -> type.equals(c.get("type").asString())).map(c -> c.get("dateHeure").asString()).toList();
    }

    private LocalDateTime dateDe(int id) {
        return jdbc.queryForObject("SELECT date_heure FROM rendez_vous WHERE id = ?", LocalDateTime.class, id);
    }

    private JsonNode corps(ResultActions reponse) throws Exception {
        return json.readTree(reponse.andReturn().getResponse().getContentAsString());
    }

    private String connecter(int utilisateurId) throws Exception {
        String email = jdbc.queryForObject("SELECT email FROM utilisateur WHERE id = ?", String.class, utilisateurId);
        return corps(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"motDePasse\":\"password\"}"))
                .andExpect(status().isOk())).get("jeton").asString();
    }
}
