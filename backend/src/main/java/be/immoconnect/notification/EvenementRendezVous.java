package be.immoconnect.notification;

import java.time.LocalDateTime;

/**
 * Changement d'état d'un rendez-vous, publié par le service métier (pattern Observer, analyse UML §3.7).
 * Le service ignore qui l'écoute : ajouter un canal de notification ne modifie pas la réservation.
 *
 * @param ancienneDate date quittée par une visite déplacée ; null pour les autres événements
 */
public record EvenementRendezVous(Integer rendezVousId, Type type, LocalDateTime ancienneDate) {

    public EvenementRendezVous(Integer rendezVousId, Type type) {
        this(rendezVousId, type, null);
    }

    public enum Type {
        /** Créneau standard réservé : l'agent doit répondre à la demande. */
        demande,
        /** Créneau premium payé : la visite est confirmée d'office. */
        confirme_par_paiement,
        confirme_par_agent,
        annule_par_membre,
        annule_par_agent,
        deplace_par_membre,
        deplace_par_agent
    }
}
