package hmgapi.mods.tbt;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static boolean mark(int c) {
        int type = Character.getType(c);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK || c == 0x200c || c == 0x200d;
    }

    // Keep the transport limit in UTF-16 units. Estimate the visible width separately.
    public static boolean fits(String text, int limit) {
        if (text == null || text.length() > limit) return false;
        int width = 0;
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE) return false;
            if (mark(c)) continue;
            boolean wide = (c >= 0x2e80 && c <= 0x9fff) || (c >= 0xac00 && c <= 0xd7af)
                    || (c >= 0xf900 && c <= 0xfaff) || (c >= 0xff01 && c <= 0xff60) || c > 0xffff;
            width += wide ? 20 : "WMwm@%".indexOf(c) >= 0 ? 15 :
                    " ilI.,:/-'".indexOf(c) >= 0 ? 6 : Character.isUpperCase(c) ? 12 : 10;
        }
        return width <= limit * 10;
    }

    private static String clean(String s) {
        StringBuilder out = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < s.length();) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c == 0x2013 || c == 0x2014 || c == 0x2011) c = '-';
            if (c == 0x2019 || c == 0x2018) c = 39;
            if (Character.isISOControl(c) || Character.isSpaceChar(c)) { space = true; continue; }
            // Drop malformed UTF-16 and directional overrides. Keep script joiners.
            if (Character.getType(c) == Character.SURROGATE ||
                    (Character.getType(c) == Character.FORMAT && !mark(c))) continue;
            if (c > 0xffff && Character.getType(c) == Character.OTHER_SYMBOL) {
                // Pictographs separate words. A long numeric route must not get joined
                // to the next route or lose its final digit at the field boundary.
                space = true;
                continue;
            }
            if (space && out.length() > 0) out.append(' ');
            space = false;
            out.appendCodePoint(c);
        }
        return Normalizer.normalize(out, Normalizer.Form.NFC);
    }

    // Only whole tokens, and only on overflow. A word in a place name can be
    // meaningful in a different language. Do not translate the name itself.
    private static final Map<String, String> SHORT = new HashMap<String, String>();
    private static final Set<String> TYPES = new HashSet<String>();
    static {
        // All road and landmark types have the same priority. A new language
        // needs only the local terms and their short forms, never place names.
        types("road Rd", "street St", "highway Hwy", "junction Jct", "avenue Ave",
              "boulevard Blvd", "drive Dr", "lane Ln", "parkway Pkwy", "expressway Expy",
              "freeway Fwy", "square Sq", "terrace Ter", "place Pl", "circle Cir",
              "avenida Av", "carretera Ctra", "autopista Aut", "paseo Pso", "praça Pç",
              "rodovia Rod", "chaussée Ch", "chemin Ch", "allée All", "autoroute A",
              "straße Str", "strasse Str", "platz Pl", "ulica ul", "улица ул", "проспект пр-т");
        types("station Stn", "university Univ", "hospital Hosp", "school Sch",
              "center Ctr", "centre Ctr", "temple Tpl");
        TYPES.add("Marg");
        SHORT.put("international", "Intl");
        SHORT.put("government", "Govt");
        SHORT.put("charging", "Chg");
    }

    private static void types(String... entries) {
        for (String entry : entries) {
            int split = entry.indexOf(' ');
            String shortForm = entry.substring(split + 1);
            SHORT.put(entry.substring(0, split), shortForm);
            TYPES.add(shortForm);
        }
    }

    private static final Pattern SHIELD = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:US [Rr]oute|[A-Z]{1,3}|[Rr]oute|[Ee]xit)[ -]?[0-9]{1,5}[A-Za-z]?(?:\\([A-Z]\\))?(?![\\p{L}\\p{N}])");

    private static String highway(String name) {
        return name.replaceAll("(?i)\\bNational Highway (?=[0-9])", "NH ")
                .replaceAll("(?i)\\bState Highway (?=[0-9])", "SH ");
    }

    static String abbreviate(String name) {
        String s = highway(name);
        StringBuilder out = new StringBuilder();
        for (String word : s.split(" ")) {
            if (word.isEmpty()) continue;
            String key = word.toLowerCase(Locale.ROOT);
            String abbr = SHORT.get(key);
            if (out.length() > 0) out.append(' ');
            out.append(abbr == null ? word : abbr);
        }
        return out.toString();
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

    private static final String TITLE = "(?:shri|sri|shree|mr|mrs|(?-i:Ms)|dr|prof|sir|smt|श्री|श्रीमती)\\.?";
    private static final Pattern LEAD = Pattern.compile(
            "(?i)^(?:(?:towards?|to|at|vers|hacia|para|richting|direction) +)?(?:" + TITLE + " +)?");
    private static final Pattern MID_TITLE = Pattern.compile("(?i) " + TITLE + " (?=\\p{L})");
    private static final Pattern DANGLING = Pattern.compile(
            "(?i).*(?:^| )(?:the|and|by|on|onto|into|after|before|at|to|of|past|towards?|de|del|du|des|la|le|en|und|via|vers|hacia|NH|SH|US|Exit|Route|&|/|-|" + TITLE + ")$");

    // Some languages put the street type first. Drop articles only when
    // needed, and drop the type before truncating the distinguishing words.
    private static final Pattern STREET_FIRST = Pattern.compile(
            "(?i)^(Rue|Via|Calle|Av|Ave|Rua|Pso|Ctra|Pl|Blvd|ул|пр-т|شارع|Str|Plaza|Piazza|Ch|Pç|Rod|ul) "
            + "(?:(?:de la|de los|de las|del|des|de|das|dos|da|do|du|la|los|le) )?(.+)$");
    private static final Pattern INITIALS = Pattern.compile("^(?:\\p{Lu}\\.? +)+");
    private static final Pattern HAS_DIGITS = Pattern.compile(".*\\p{Nd}.*");
    private static final Pattern DIRECTION = Pattern.compile("(?i)\\b(North|South|East|West)\\b");

    private static String directions(String s) {
        Matcher m = DIRECTION.matcher(s);
        StringBuffer result = new StringBuffer();
        while (m.find()) m.appendReplacement(result, m.group().substring(0, 1).toUpperCase(Locale.ROOT));
        return m.appendTail(result).toString();
    }

    private static String withoutLead(String s) {
        String rest = LEAD.matcher(s).replaceFirst("");
        return rest.isEmpty() ? s : rest;
    }

    // The cluster can elide a long word, but its transport cannot accept an
    // oversized string. Use a character boundary, never half of a route number.
    private static String elide(String word, int limit) {
        if (limit < 4 || (limit < CARD && word.length() < 6) || HAS_DIGITS.matcher(word).matches()) return "";
        BreakIterator it = BreakIterator.getCharacterInstance(Locale.ROOT);
        it.setText(word);
        String best = "";
        for (int i = it.next(); i != BreakIterator.DONE && i < word.length(); i = it.next()) {
            if (i >= limit) break;
            int prev = word.codePointBefore(i);
            if (prev == 0x200d || mark(word.codePointAt(i)) || "-/ '".indexOf(prev) >= 0) continue;
            String candidate = word.substring(0, i) + "…";
            if (!fits(candidate, limit)) break;
            best = candidate;
        }
        return limit < CARD && (best.length() - 1) * 3 < word.length() * 2 ? "" : best;
    }

    public static String compact(String raw, int limit) {
        if (raw == null || raw.isEmpty()) return raw;
        if (limit <= 0) return "";
        String s = clean(text(raw));
        if (fits(s, limit)) return s;
        s = s.replaceFirst("(?i)^Stay on ", "").replace(" - Stay on ", " - ")
                .replaceFirst("(?i)^Exit the roundabout$", "Exit roundabout")
                .replaceFirst("(?i)^Turn left onto the ", "Left onto ")
                .replaceFirst("(?i)^Turn right onto the ", "Right onto ")
                .replaceFirst("(?i)^towards? ", "To ");
        if (fits(s, limit)) return s;
        s = highway(s);
        if (fits(s, limit)) return s;
        s = abbreviate(s);
        if (fits(s, limit)) return s;

        // Alternatives are separated by spaced slashes. Keep an explicit
        // route shield if it appears in an alias; never show half of one.
        String primary = s.split(" / ", 2)[0].trim();
        String name = withoutLead(primary.replaceFirst(" +\\([^()]+\\)$", ""));
        // An internal "Dr" can be Drive. Keep ambiguous road types intact.
        if (!fits(name, limit) && !name.contains(" Dr ")) name = MID_TITLE.matcher(name).replaceAll(" ");
        Matcher route = SHIELD.matcher(s);
        String shield = route.find() ? route.group() : "";
        if (!shield.isEmpty() && !name.contains(shield)) {
            if (fits(name + " / " + shield, limit)) return name + " / " + shield;
            if (fits(shield, limit)) return shield;
        }
        if (fits(primary, limit)) return primary;
        if (fits(name, limit)) return name;
        Matcher first = STREET_FIRST.matcher(name);
        if (first.matches()) {
            String body = first.group(2);
            String shorter = first.group(1) + " " + body;
            if (fits(shorter, limit)) return shorter;
            if (fits(body, limit)) return body;
            name = body;
        }
        // Direction qualifiers are useful even when only their initials fit.
        String shortDir = directions(name);
        if (fits(shortDir, limit)) return shortDir;

        // Retain the complete name before using initials for a dedication.
        // "Westminster Bridge" identifies the road better than "W Bridge Rd".
        int last = name.lastIndexOf(' ');
        boolean hasType = last > 0 && TYPES.contains(name.substring(last + 1));
        String stem = hasType ? name.substring(0, last) : name;
        String pair = stem.replace(" - ", "-");
        if (fits(pair, limit)) return pair;
        if (hasType && stem.endsWith(" Main")) {
            String district = stem.substring(0, stem.length() - 5);
            if (fits(district, limit)) return district;
        }

        // A long dedication often fits with initials and its surname or landmark.
        // Keep numbers and directions intact. Never abbreviate a word inside another.
        if (hasType && shield.isEmpty() && stem.matches("[\\p{L}\\p{M} ]+")) {
            String[] parts = name.split(" ");
            for (int i = 0; i < parts.length - 2; i++) {
                String part = parts[i];
                if (!part.matches("\\p{Lu}\\p{Ll}{2,}") || part.matches("North|South|East|West|New|Old|Main|Upper|Lower")) break;
                parts[i] = part.substring(0, Character.charCount(part.codePointAt(0)));
                StringBuilder sb = new StringBuilder();
                for (String w : parts) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(w);
                }
                String candidate = sb.toString();
                if (fits(candidate, limit)) return candidate;
            }
        }
        // Do not leave a lone initial when the following word overflows.
        if (shield.isEmpty()) {
            String bare = INITIALS.matcher(name).replaceFirst("");
            if (!bare.isEmpty()) name = bare;
        }
        String best = "";
        StringBuilder line = new StringBuilder();
        String[] words = name.replace(" - ", "-").split(" ");
        for (int k = 0; k < words.length; k++) {
            String word = words[k];
            int dash = word.indexOf('-');
            if (dash > 2 && dash + 1 < word.length() && !fits(word, limit)
                    && Character.isLetter(word.codePointAt(0)) && Character.isLetter(word.codePointAt(dash + 1)))
                word = word.substring(0, word.offsetByCodePoints(0, 1)) + word.substring(dash);
            if (line.length() > 0) line.append(' ');
            line.append(word);
            String candidate = line.toString();
            if (!fits(candidate, limit)) {
                if (best.isEmpty()) {
                    best = fits(word, limit) ? word : elide(word, limit);
                } else if (candidate.equals(best + " " + word)) {
                    // Keep a nearly complete identifying word, but never a
                    // fragment of a number or a two-letter road suffix.
                    String partial = elide(word, limit - best.length() - 1);
                    if (!partial.isEmpty() && fits(best + " " + partial, limit)) best += " " + partial;
                }
                break;
            }
            if (DANGLING.matcher(candidate).matches() || (k + 1 < words.length
                    && SHIELD.matcher(word + " " + words[k + 1]).matches())) continue;
            best = candidate;
        }
        best = best.replaceFirst("[,/& -]+$", "");
        if (!shield.isEmpty() && !best.contains(shield) && fits(shield, limit)) return shield;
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
