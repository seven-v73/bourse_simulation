package bourse.serveur;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Dossier des données : le même sous Windows et Linux, quel que soit le dossier de lancement")
class DossierDonneesTest {

    private static final Path JAR = Path.of("/opt/cotalis/bourse.jar");

    @Test
    @DisplayName("-Dcotalis.donnees a toujours la priorité")
    void propriete() {
        assertEquals(Path.of("/srv/base"), ServeurBourse.dossierDonnees("/srv/base", "/app/Cotalis", JAR, Map.of(), "Linux", "/home/u"));
    }

    @Test
    @DisplayName("Lancé avec bourse.jar : donnees/ à côté du jar, pas dans le dossier courant")
    void aCoteDuJar() {
        assertEquals(Path.of("/opt/cotalis/donnees"), ServeurBourse.dossierDonnees(null, null, JAR, Map.of(), "Windows 11", "/home/u"));
        assertEquals(Path.of("donnees"), ServeurBourse.dossierDonnees(null, null, null, Map.of(), "Linux", "/home/u"));
    }

    @Test
    @DisplayName("Application empaquetée : dossier de données de l'utilisateur, propre à chaque système")
    void applicationEmpaquetee() {
        assertEquals(Path.of("/u/AppData/Local", "Cotalis"),
                ServeurBourse.dossierDonnees(null, "C:/Cotalis/Cotalis.exe", JAR, Map.of("LOCALAPPDATA", "/u/AppData/Local"), "Windows 11", "/u"));
        assertEquals(Path.of("/u", "AppData", "Local", "Cotalis"),
                ServeurBourse.dossierDonnees(null, "C:/Cotalis/Cotalis.exe", JAR, Map.of(), "Windows 10", "/u"));
        assertEquals(Path.of("/home/u/.local/share/cotalis"),
                ServeurBourse.dossierDonnees(null, "/opt/Cotalis/bin/Cotalis", JAR, Map.of(), "Linux", "/home/u"));
        assertEquals(Path.of("/data/xdg/cotalis"),
                ServeurBourse.dossierDonnees(null, "/opt/Cotalis/bin/Cotalis", JAR, Map.of("XDG_DATA_HOME", "/data/xdg"), "Linux", "/home/u"));
        assertEquals(Path.of("/Users/u/Library/Application Support/Cotalis"),
                ServeurBourse.dossierDonnees(null, "/Applications/Cotalis.app", JAR, Map.of(), "Mac OS X", "/Users/u"));
    }
}
