package bourse.serveur;

import bourse.commun.InfoTitre;

import java.util.List;

/** Écouteur local (même JVM) des événements du marché : utilisé par les banques. */
public interface EcouteurMarche {

    /** Appelé après chaque pas de cotation et chaque ordre exécuté. */
    void coursMisAJour(List<InfoTitre> titres);

    /** Appelé quand une obligation détache son coupon annuel. */
    void couponDetache(Obligation obligation);
}
