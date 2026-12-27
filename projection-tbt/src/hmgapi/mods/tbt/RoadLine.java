package hmgapi.mods.tbt;

/**
 * The road line (updateTPCrossroadName), as the car's own navigation sends it: only when it
 * changes, and again every REFRESH_MS (a cluster that missed one gets it), not with every
 * resend of the maneuver (about every 1.3 s under Android Auto). AaTurns and CpTurns keep one each.
 */
public final class RoadLine {
    public static final long REFRESH_MS = 10000;
    static final String ROUNDABOUT_PREFIX = "At the roundabout, ";
    String sent;
    long at;

    /** whether this road line goes out now; then line() is its text (text()) */
    public boolean due(String road, long now) {
        String r = text(road);
        if (r != null && r.equals(sent) && now - at < REFRESH_MS) return false;
        sent = r;
        at = now;
        return true;
    }

    /** the line due() let through */
    public String line() {
        return sent;
    }

    /** the next line goes out whatever it is (a new route) */
    public void forget() {
        sent = null;
    }

    /**
     * Maps' roundabout line "At the roundabout, take the 2nd exit" is cut off by the cluster
     * before the exit (a Creta Electric's): "Take the 2nd exit" fits, and the icon shows the
     * roundabout. Any other text as it is.
     */
    public static String text(String road) {
        if (road == null || road.length() <= ROUNDABOUT_PREFIX.length()
                || !road.regionMatches(true, 0, ROUNDABOUT_PREFIX, 0, ROUNDABOUT_PREFIX.length())) return road;
        String rest = road.substring(ROUNDABOUT_PREFIX.length()).trim();
        return rest.isEmpty() ? road : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
    }

    // Conservative display budgets, not protocol maxima. Page 2 has a wider line.
    public static final int CARD = 18, PAGE = 28;

    // SU2IEV 260902 ClusterService.updateTPTurnList copies 40 UTF-16LE
    // bytes per name. The separate 10-byte exit field only gets 0..254
    // from AA or an empty string from CarPlay. New F2 cards use CARD.
    public static String listName(String text) {
        return compact(text, 40 / 2);
    }

    public static boolean fits(String text, int limit) {
        if (text == null || text.length() > limit) return false;
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 32 || ch > 126) return false;
            width += "WMwm@%".indexOf(ch) >= 0 ? 15 :
                    " ilI.,:/-'".indexOf(ch) >= 0 ? 6 : ch >= 'A' && ch <= 'Z' ? 12 : 10;
        }
        return width <= limit * 10;
    }

    private static String clean(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\u2013' || ch == '\u2014' || ch == '\u2011') ch = '-';
            if (ch == '\u2019' || ch == '\u2018') ch = 39;
            if (ch < 33 || ch > 126) {
                if (Character.getType(ch) != Character.NON_SPACING_MARK) space = true;
                continue;
            }
            if (space && out.length() != 0) out.append(' ');
            space = false;
            out.append(ch);
        }
        return out.toString();
    }

    // Short forms that keep every route number, qualifier and street name.
    static String abbreviate(String name) {
        String s = name.replaceAll("(?i)\\bNational Highway (?=[0-9])", "NH ")
                .replaceAll("(?i)\\bState Highway (?=[0-9])", "SH ");
        return s.replaceAll("(?i)\\bRoad\\b", "Rd")
                .replaceAll("(?i)\\bStreet\\b", "St")
                .replaceAll("(?i)\\bHighway\\b", "Hwy")
                .replaceAll("(?i)\\bJunction\\b", "Jct")
                .replaceAll("(?i)\\bAvenue\\b", "Ave");
    }

    // A preview must never remove words from the primary line to fit another turn.
    static String followedBy(String base, String cue) {
        String full = base + " then " + cue;
        if (fits(full, CARD)) return full;
        String shorter = abbreviate(base);
        full = shorter + " then " + cue;
        if (fits(full, CARD)) return full;
        if (fits(base, CARD)) return base;
        String current = card(base);
        return current.isEmpty() ? base : current;
    }

    // Preserve identifiers and whole words. Never pass a partial road number,
    // dangling separator or chopped character to the cluster.
    public static String compact(String raw, int limit) {
        if (raw == null || raw.isEmpty()) return raw;
        String s = clean(text(raw));
        if (fits(s, limit)) return s;
        if (s.startsWith("Stay on ")) s = s.substring(8);
        s = s.replace(" - Stay on ", " - ");
        if (fits(s, limit)) return s;
        if (s.regionMatches(true, 0, "toward ", 0, 7)) s = "To " + s.substring(7);
        s = abbreviate(s.replace(" - ", " "));
        String best = "";
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            // Long two-town road names can use the first town's initial.
            int dash = word.indexOf('-');
            if (dash > 2 && dash + 1 < word.length() && !fits(word, limit)
                    && Character.isLetter(word.charAt(0)) && Character.isLetter(word.charAt(dash + 1)))
                word = word.substring(0, 1) + word.substring(dash);
            if (line.length() > 0) line.append(' ');
            line.append(word);
            if (!fits(line.toString(), limit)) break;
            if ("-".equals(word) || "/".equals(word) || "&".equals(word)
                    || "NH".equals(word) || "SH".equals(word) || "toward".equalsIgnoreCase(word)
                    || "on".equals(word) || "at".equals(word) || "to".equalsIgnoreCase(word)) continue;
            best = line.toString();
        }
        while (best.length() > 0 && ",/- ".indexOf(best.charAt(best.length()-1)) >= 0)
            best = best.substring(0, best.length()-1);
        return best;
    }

    public static String card(String text) {
        return compact(text, CARD);
    }

    public static String page(String text) {
        String s = compact(text, PAGE);
        return s != null && s.isEmpty() && !text.isEmpty() ? "Destination" : s;
    }
}
