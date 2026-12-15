package be.immoconnect.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

/** Nouvelle date d'une visite (RA18). Le bien, l'agent et le membre ne changent pas. */
public record RequeteDeplacement(
        @NotNull(message = "la nouvelle date de la visite est obligatoire")
        @Future(message = "la date de la visite doit être future") LocalDateTime dateHeure) {
}
