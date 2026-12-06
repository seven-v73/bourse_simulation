package bourse.commun;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Message de la banque à un client : alerte de découvert, liquidités inactives, virement
 * automatique, règlement à terme... Poussé en direct aux postes connectés et conservé
 * dans la messagerie du compte.
 *
 * @param id          numéro du message dans le compte (croissant)
 * @param dateSimulee jour de bourse simulé (« 12 févr. 2026 »)
 * @param lu          vrai si le client a déjà consulté sa messagerie depuis
 */
public record MessageClient(long id, LocalDateTime date, String dateSimulee, NatureMessage nature,
                            String titre, String texte, boolean lu) implements Serializable {

    public MessageClient avecLu(boolean estLu) {
        return new MessageClient(id, date, dateSimulee, nature, titre, texte, estLu);
    }
}
