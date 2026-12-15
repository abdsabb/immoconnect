package be.immoconnect.repositories;

import be.immoconnect.entities.RendezVous;
import be.immoconnect.entities.StatutRendezVous;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface RendezVousRepository extends JpaRepository<RendezVous, Integer> {

    /** Statuts qui occupent un créneau : un rendez-vous annulé ou honoré libère l'agenda. */
    List<StatutRendezVous> ACTIFS = List.of(StatutRendezVous.demande, StatutRendezVous.confirme);

    @EntityGraph(attributePaths = {"membre", "agent", "bien", "paiement"})
    List<RendezVous> findByMembreIdOrderByDateHeureDesc(Integer membreId);

    @EntityGraph(attributePaths = {"membre", "agent", "bien", "paiement"})
    List<RendezVous> findByAgentIdOrderByDateHeureDesc(Integer agentId);

    @EntityGraph(attributePaths = {"membre", "agent", "bien", "paiement"})
    Optional<RendezVous> findWithDetailsById(Integer id);

    /** L'agent dont l'agenda porte ce rendez-vous : c'est lui qu'il faut verrouiller avant de lire le rendez-vous. */
    @Query("select r.agent.id from RendezVous r where r.id = :id")
    Optional<Integer> agentDuRendezVous(Integer id);

    /** Relit le rendez-vous sous verrou : une annulation validée entre-temps est vue avant de le déplacer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RendezVous r where r.id = :id")
    Optional<RendezVous> verrouiller(Integer id);

    /** Visites d'un membre qui occupent encore un créneau après l'instant donné. */
    @EntityGraph(attributePaths = {"membre", "agent", "bien", "paiement"})
    List<RendezVous> findByMembreIdAndStatutInAndDateHeureAfter(Integer membreId, Collection<StatutRendezVous> statuts, LocalDateTime apres);

    boolean existsByAgentIdAndDateHeureAndStatutIn(Integer agentId, LocalDateTime dateHeure, Collection<StatutRendezVous> statuts);

    boolean existsByMembreIdAndDateHeureAndStatutIn(Integer membreId, LocalDateTime dateHeure, Collection<StatutRendezVous> statuts);

    /** Un bien qui a déjà reçu une demande de visite garde son historique : il ne se supprime pas. */
    boolean existsByBienId(Integer bienId);

    boolean existsByBienIdAndStatutInAndDateHeureAfter(Integer bienId, Collection<StatutRendezVous> statuts, LocalDateTime apres);

    /** Visites à venir par bien et par statut, pour un agent : lignes [identifiant du bien, statut, nombre]. */
    @Query("""
            select r.bien.id, r.statut, count(r) from RendezVous r
            where r.agent.id = :agentId and r.statut in :statuts and r.dateHeure > :apres
            group by r.bien.id, r.statut
            """)
    List<Object[]> compterAVenirParBien(Integer agentId, Collection<StatutRendezVous> statuts, LocalDateTime apres);

    /** Visites d'un agent qui occupent un créneau dans la période [du, au[, dans l'ordre chronologique. */
    @EntityGraph(attributePaths = {"membre", "agent", "bien", "paiement"})
    @Query("""
            select r from RendezVous r
            where r.agent.id = :agentId and r.statut in :statuts and r.dateHeure >= :du and r.dateHeure < :au
            order by r.dateHeure
            """)
    List<RendezVous> actifsDeLAgentEntre(Integer agentId, Collection<StatutRendezVous> statuts, LocalDateTime du, LocalDateTime au);

    /** Créneaux déjà pris dans l'agenda d'un agent sur une période. */
    @Query("""
            select r.dateHeure from RendezVous r
            where r.agent.id = :agentId and r.statut in :statuts and r.dateHeure between :du and :au
            """)
    List<LocalDateTime> creneauxOccupes(Integer agentId, Collection<StatutRendezVous> statuts, LocalDateTime du, LocalDateTime au);
}
