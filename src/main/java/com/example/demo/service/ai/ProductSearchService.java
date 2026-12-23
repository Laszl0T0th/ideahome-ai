package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ai.rag.RagProperties;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import java.util.function.BiFunction;

@Service
@Slf4j
public class ProductSearchService {
    private final AIProperties settings;
    private final RankingSettings ranking;

    public ProductSearchService(AIProperties settings) {
        this(settings, RankingSettings.DEFAULT);
    }

    @Autowired
    public ProductSearchService(AIProperties settings, RagProperties rag) {
        this(settings, rag.getRanking());
    }

    public ProductSearchService(AIProperties settings, RankingSettings ranking) {
        this.settings = settings;
        this.ranking = ranking;
    }

    private static final int MIN_SCORE = 15;
    private static final Set<String> STOP_WORDS = tokens(
            "und oder mit für ein eine einer einem das der die ist sind von auf in den " +
            "the and for with this that from into your have has are was were smart home " +
            "what which one ones how use can its you about tell me please would like");

    // Explicit categories are narrower than feature intents such as voice control or sleep.
    private static final Map<String, Set<String>> CATEGORIES = Map.of(
            "lighting", tokens("lighting lamp lamps light lights bulb bulbs lightbulb lightbulbs lampe lampen licht " +
                    "leuchte leuchten glühbirne glühbirnen beleuchtung lámpa lámpák lámpát lámpákat izzó izzók izzót izzókat " +
                    "okoslámpa okoslámpák okosizzó okosizzók világítás"),
            "thermostats", tokens("thermostat thermostats thermostate thermostaten heizkörperthermostat heizkörperthermostate " +
                    "termosztat termosztát termosztátok termosztátot termosztátokat"),
            "security", tokens("security sicherheit sicherheitstechnik biztonság cam doorbell"),
            "speakers", tokens("speaker speakers loudspeaker loudspeakers lautsprecher lautsprechern " +
                    "hangszóró hangszórók hangszórót hangszórókat hangfal hangfalak"),
            "home hubs", tokens("hub hubs zentrale zentralen központ központok"),
            "fitness", tokens("fitness fitnessgerät fitnessgeräte fitnesstracker fitnesz"),
            "wellness", tokens("wellness"),
            "cleaning", tokens("cleaning vacuum vacuums saugroboter staubsauger staubsaugerroboter reinigung " +
                    "porszívó porszívók robotporszívó robotporszívók takarítás"),
            "entertainment", tokens("entertainment tv tvs fernseher unterhaltung tévé tévék szórakozás"));

    private static final Map<String, Set<String>> SYNONYMS = Map.of(
            "cam", tokens("camera cameras cams kamera kameras kamerák kamerát kamerákat überwachungskamera überwachungskameras"),
            "doorbell", tokens("doorbells türklingel türklingeln videotürklingel videotürklingeln csengő csengők ajtócsengő ajtócsengők"),
            "voice", tokens("hangvezérlés"),
            "sleep", tokens("schlaf alvás"));

    private enum Intent {
        CLIMATE("thermostat thermostats thermostate temperature temperatures temperatur heating heat cooling climate " +
                "energiesparen warm cold energy energie energieeffizient raumtemperaturregelung heizung klima termosztat fűtés",
                "thermostat thermostats thermostate termosztat"),
        LIGHT("lamp lamps lampe lampen light lights lighting beleuchtung color brightness rgb licht illumination ambient lámpa világítás",
                "lamp lamps lampe lampen licht lighting beleuchtung lámpa"),
        SECURITY("camera cameras kamera cam security surveillance bewegung motion doorbell alarm überwachung video " +
                "detection monitoring notifications sicherheitstechnik biztonság",
                "camera kamera cam doorbell security sicherheit sicherheitstechnik"),
        VOICE("voice sprach assistant alexa speaker speakers lautsprecher sprachsteuerung sprachbefehle audio echo " +
                "hub hubs automation steuerung music hangszóró vezérlés",
                "alexa echo speaker speakers lautsprecher hub hubs sprachsteuerung sprachbefehle"),
        FITNESS("fitness fitnessgeräte health sleep sleeptracking tracker wellness activity pulse heart recovery steps calories " +
                "wellbeing sport schlaf aktivität aktivitás alvás", "fitness fitnessgeräte sleep tracker wellness oura smartsleep"),
        CLEANING("robot vacuum saugroboter cleaning reinigung mapping floor dust reinigungsgeräte kartierung navigation porszívó",
                "robot vacuum saugroboter cleaning reinigen reinigungsgeräte"),
        MEDIA("tv streaming multimedia entertainment", "tv streaming multimedia entertainment");

        final Set<String> queryTerms;
        final Set<String> productTerms;

        Intent(String queryTerms, String productTerms) {
            this.queryTerms = tokens(queryTerms);
            this.productTerms = tokens(productTerms);
        }

        int penalty(Set<Intent> product) {
            return switch (this) {
                case CLIMATE -> product.contains(LIGHT) || product.contains(SECURITY) || product.contains(VOICE) ? 15 : 0;
                case LIGHT -> product.contains(CLIMATE) || product.contains(SECURITY) ? 15 : 0;
                case SECURITY -> product.contains(LIGHT) || product.contains(CLIMATE) ? 15 : 0;
                case VOICE -> product.contains(SECURITY) || product.contains(CLIMATE) ? 10 : 0;
                default -> 0;
            };
        }
    }

    private static final Pattern CHEAPEST = Pattern.compile(
            "(?U)\\b(cheapest|least expensive|lowest pric(?:e|ed)|legolcs[oó]bb(?:ak)?|(?:günstig|billig)ste[nrsm]?)\\b");
    private static final Pattern MOST_EXPENSIVE = Pattern.compile(
            "(?U)\\b(most expensive|priciest|highest pric(?:e|ed)|legdr[aá]g[aá]bb(?:ak)?|teuerste[nrsm]?)\\b");
    private static final Set<String> PRODUCT_NOUNS = tokens("product products produkt produkte gerät geräte termék termékek");
    private static final String AMOUNT = "\\d(?:[\\d.,'’\\h]*\\d)?";
    private static final Pattern BUDGET = Pattern.compile(
            "(?iu)\\b(?<prefix>under|below|less than|up to|unter|max(?:imum)?|bis|legfeljebb|kevesebb mint)"
            + "\\.?\\h*(?:\\$|USD)?\\h*(?<after>" + AMOUNT + ")"
            + "|\\b(?<before>" + AMOUNT + ")\\h*(?:\\$|USD|dollár)?\\h*-?(?<suffix>alatt|alatti|ig)\\b");
    private static final Set<String> INCLUSIVE = Set.of("max", "maximum", "bis", "up to", "legfeljebb", "ig");
    private static final Pattern MONEY = Pattern.compile(
            "(?<whole>\\d+|\\d{1,3}(?<group>[., '])\\d{3}(?:\\k<group>\\d{3})*)"
            + "(?:(?<point>[.,])(?<fraction>\\d{1,2}))?");
    private static final Pattern FOLLOW_UP = Pattern.compile(
            "(?U)\\b(it|its|those|these|them|which one|cheaper|price|stock|compare|cost|wie viel|preis|davon|günstiger|ára|mennyibe)\\b");

    public static String normalize(String text) {
        return Objects.toString(text, "").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static Set<String> tokens(String text) {
        var words = new HashSet<>(Arrays.asList(normalize(text).split(" ")));
        words.remove("");
        return words;
    }

    private static Set<String> keywords(String text) {
        var words = tokens(text);
        words.removeAll(STOP_WORDS);
        words.removeIf(w -> w.length() < 3 && !w.equals("tv") && !w.equals("s7"));
        return words;
    }

    private record Match(ProductDto product, int score, boolean named) {}

    private Match rank(ProductDto product, Set<String> query, Set<Intent> intents) {
        var name = keywords(product.name());
        // Localized catalog names may append a German device type to a model name.
        var alias = keywords(normalize(product.name()).replace("smart things", "smartthings")
                .replaceFirst(" (smart lautsprecher|saugroboter)$", "")
                .replaceFirst(" lampe$", " lamp"));
        var category = keywords(product.category());
        var words = keywords(product.description());
        words.addAll(name);
        words.addAll(category);
        var types = EnumSet.noneOf(Intent.class);
        for (var intent : Intent.values()) {
            if (!Collections.disjoint(words, intent.productTerms)) types.add(intent);
        }

        int score = 0;
        for (var word : query) {
            if (!words.contains(word)) continue;
            score += word.length() > 7 ? 4 : 2;
            if (name.contains(word)) score += 20;
            else if (category.contains(word)) score += 15;
        }
        boolean named = !name.isEmpty() && query.containsAll(name);
        if (!alias.isEmpty() && query.containsAll(alias)) named = true;
        if (named) score += 50;
        if (intents.contains(Intent.CLIMATE) && words.contains("temperature")) score += 10;
        for (var intent : intents) {
            if (types.contains(intent)) score += 30;
            // A comparison can explicitly request both categories.
            else if (Collections.disjoint(types, intents)) score -= intent.penalty(types);
        }
        log.debug("Product {} relevance score {}", product.id(), score);
        return new Match(product, score, named);
    }

    // A three-digit group is always thousands. A decimal part can only have one or two digits.
    private static BigDecimal parseAmount(String text) {
        var amount = MONEY.matcher(text.replaceAll("\\h", " ").replace('’', '\''));
        if (!amount.matches()) return null;
        String group = amount.group("group");
        String whole = amount.group("whole");
        if (group != null) {
            if (group.equals(amount.group("point"))) return null;
            whole = whole.replace(group, "");
        }
        String fraction = amount.group("fraction");
        return new BigDecimal(fraction == null ? whole : whole + "." + fraction);
    }

    private static Set<String> expandQuery(Set<String> query) {
        SYNONYMS.forEach((keyword, forms) -> {
            if (!Collections.disjoint(query, forms)) query.add(keyword);
        });
        var categories = new HashSet<String>();
        CATEGORIES.forEach((category, forms) -> {
            if (!Collections.disjoint(query, forms)) categories.add(category);
        });
        for (String category : categories) query.addAll(keywords(category));
        return categories;
    }

    private static String categoryOf(ProductDto product) {
        String label = normalize(product.category());
        label = switch (label) {
            case "intelligente beleuchtung" -> "lighting";
            case "intelligente geräte" -> "home hubs";
            case "intelligente lautsprecher" -> "speakers";
            case "reinigungsgeräte" -> "cleaning";
            case "multimedia geräte" -> "entertainment";
            case "wellness produkte" -> "wellness";
            default -> label;
        };
        if (CATEGORIES.containsKey(label)) return label;
        if (CATEGORIES.containsKey(label + "s")) return label + "s";
        for (var entry : CATEGORIES.entrySet()) {
            if (entry.getValue().contains(label)) return entry.getKey();
        }
        return label;
    }

    private static boolean explicitCategory(ProductDto product, Set<String> query) {
        String category = normalize(product.category());
        return query.contains(category)
                || (category.endsWith("s") && query.contains(category.substring(0, category.length() - 1)));
    }

    public List<ProductDto> find(String message, List<ProductDto> products, List<Long> previous) {
        return find(message, products, previous, (text, candidates) -> Map.of());
    }

    public List<ProductDto> find(String message, List<ProductDto> products, List<Long> previous,
            BiFunction<String, List<ProductDto>, Map<Long, Double>> semantic) {
        return find(message, products, previous, semantic, null);
    }

    public record Stages(String route, List<Long> eligible, List<Long> lexical, List<Long> ranked) {}

    public List<ProductDto> find(String message, List<ProductDto> products, List<Long> previous,
            BiFunction<String, List<ProductDto>, Map<Long, Double>> semantic,
            java.util.function.Consumer<Stages> diagnostics) {
        String normalized = normalize(message);
        if (normalized.isEmpty()) return List.of();

        var budget = BUDGET.matcher(message);
        boolean limited = budget.find();
        BigDecimal max;
        boolean inclusive;
        if (limited) {
            boolean prefix = budget.group("prefix") != null;
            max = parseAmount(budget.group(prefix ? "after" : "before"));
            if (max == null) return List.of();
            String operator = budget.group(prefix ? "prefix" : "suffix");
            inclusive = INCLUSIVE.contains(operator.toLowerCase(Locale.ROOT));
        } else {
            max = null;
            inclusive = false;
        }

        boolean cheapest = CHEAPEST.matcher(normalized).find();
        boolean mostExpensive = MOST_EXPENSIVE.matcher(normalized).find();
        boolean priceSearch = limited || cheapest || mostExpensive;
        String terms = limited ? normalize(budget.replaceFirst(" ")) : normalized;
        if (cheapest) terms = CHEAPEST.matcher(terms).replaceAll(" ");
        if (mostExpensive) terms = MOST_EXPENSIVE.matcher(terms).replaceAll(" ");
        var query = keywords(terms);
        if (priceSearch) query.removeAll(PRODUCT_NOUNS);
        var categories = expandQuery(query);
        var intents = EnumSet.noneOf(Intent.class);
        for (var intent : Intent.values()) {
            if (!Collections.disjoint(query, intent.queryTerms)) intents.add(intent);
        }

        // Preserve price filters for custom categories outside the multilingual vocabulary.
        boolean byCategory = categories.isEmpty() && priceSearch
                && products.stream().anyMatch(p -> explicitCategory(p, query));
        var matches = products.stream()
                .filter(p -> !byCategory || explicitCategory(p, query))
                .map(p -> rank(p, query, intents))
                .filter(m -> categories.isEmpty() || categories.contains(categoryOf(m.product()))
                        || (!priceSearch && m.named()))
                .toList();
        boolean direct = matches.stream().anyMatch(m -> m.score() >= MIN_SCORE);
        boolean follow = !direct && !previous.isEmpty() && FOLLOW_UP.matcher(terms).find();
        boolean general = !direct && !follow && intents.isEmpty()
                && (priceSearch || query.contains("recommendations") || !Collections.disjoint(query, PRODUCT_NOUNS));
        Comparator<Match> order = Comparator.comparingInt(Match::score).reversed();
        Comparator<Match> byPrice = Comparator.comparing(m -> m.product().price());
        if (mostExpensive) {
            order = byPrice.reversed();
        } else if (cheapest || normalized.contains("cheap") || query.contains("günstiger")) {
            order = byPrice;
        } else if (limited) {
            order = order.thenComparing(byPrice);
        }
        // Keep exact names, explicit prices and session references deterministic.
        String route;
        if (priceSearch) route = "Price";
        else if (follow) route = "Follow-up";
        else if (matches.stream().anyMatch(Match::named)) route = "Named product";
        else if (!direct && FOLLOW_UP.matcher(terms).find()) route = "Reference";
        else if (normalized.contains("cheap") || query.contains("günstiger")) route = "Price order";
        else route = "Hybrid";
        Map<Long, Double> scores = route.equals("Hybrid")
                ? semantic.apply(message, matches.stream().map(Match::product).toList()) : Map.of();
        List<Long> lexical = List.of();
        if (!scores.isEmpty() || diagnostics != null) {
            lexical = matches.stream().filter(m -> m.score() >= MIN_SCORE || general)
                    .sorted(order).map(m -> m.product().id()).toList();
            if (!scores.isEmpty()) order = HybridRanker.order(lexical, scores, m -> m.product().id(), ranking);
        }
        var ranked = matches.stream()
                .filter(m -> m.score() >= MIN_SCORE || general || scores.containsKey(m.product().id())
                        || (follow && previous.contains(m.product().id())))
                .filter(m -> !limited || m.product().price().compareTo(max) < (inclusive ? 1 : 0))
                .sorted(order).map(Match::product);
        if (diagnostics != null) {
            var ordered = ranked.toList();
            diagnostics.accept(new Stages(route, matches.stream().map(m -> m.product().id()).toList(),
                    lexical, ordered.stream().map(ProductDto::id).toList()));
            ranked = ordered.stream();
        }
        if (!priceSearch && categories.size() > 1) {
            // Give each requested category a place before filling the shortlist with alternatives.
            var ordered = ranked.toList();
            var firstByCategory = new LinkedHashMap<String, ProductDto>();
            for (var product : ordered) firstByCategory.putIfAbsent(categoryOf(product), product);
            var balanced = new LinkedHashSet<>(firstByCategory.values());
            balanced.addAll(ordered);
            ranked = balanced.stream();
        }
        return ranked.limit(settings.getMaxProducts()).toList();
    }
}
