package bourse.web;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Écriture JSON minimale (objets, listes, textes, nombres, booléens) sans dépendance. */
final class Json {

    private Json() {
    }

    /** Objet JSON à partir de paires clé / valeur : {@code objet("a", 1, "b", "x")}. */
    static Map<String, Object> objet(Object... paires) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < paires.length; i += 2) {
            m.put((String) paires[i], paires[i + 1]);
        }
        return m;
    }

    static String ecrire(Object valeur) {
        StringBuilder sb = new StringBuilder();
        ecrire(sb, valeur);
        return sb.toString();
    }

    private static void ecrire(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String s) {
            texte(sb, s);
        } else if (v instanceof Double d) {
            nombre(sb, d);
        } else if (v instanceof Float f) {
            nombre(sb, f);
        } else if (v instanceof Number || v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Map<?, ?> m) {
            sb.append('{');
            boolean premier = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!premier) {
                    sb.append(',');
                }
                premier = false;
                texte(sb, String.valueOf(e.getKey()));
                sb.append(':');
                ecrire(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof Collection<?> c) {
            sb.append('[');
            boolean premier = true;
            for (Object o : c) {
                if (!premier) {
                    sb.append(',');
                }
                premier = false;
                ecrire(sb, o);
            }
            sb.append(']');
        } else if (v instanceof double[] t) {
            sb.append('[');
            for (int i = 0; i < t.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                nombre(sb, t[i]);
            }
            sb.append(']');
        } else {
            texte(sb, v.toString());
        }
    }

    private static void nombre(StringBuilder sb, double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            sb.append("null");
        } else if (d == Math.rint(d) && Math.abs(d) < 1e15) {
            sb.append((long) d);
        } else {
            sb.append(Math.round(d * 1e6) / 1e6);
        }
    }

    private static void texte(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20 || c == '<' || c == '>' || c == '&') {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
