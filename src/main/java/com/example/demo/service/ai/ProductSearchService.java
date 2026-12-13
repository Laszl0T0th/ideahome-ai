package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductSearchService {
    private final AIProperties settings;
    private static final int MIN_SCORE = 15;
    private static final Set<String> STOP_WORDS = tokens(
            "und oder mit für ein eine einer einem das der die ist sind von auf in den " +
            "the and for with this that from into your have has are was were smart home " +
            "what which one ones how use can its you about tell me please would like");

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

    private static final Pattern BUDGET = Pattern.compile(
            "(?iu)\\b(under|below|less than|up to|unter|max|bis)\\s*\\$?\\s*(\\d+(?:[.,]\\d{1,2})?)");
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

    private record Match(ProductDto product, int score) {}

    private Match rank(ProductDto product, Set<String> query, Set<Intent> intents) {
        var name = keywords(product.name());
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
        if (!name.isEmpty() && query.containsAll(name)) score += 50;
        if (intents.contains(Intent.CLIMATE) && words.contains("temperature")) score += 10;
        for (var intent : intents) {
            if (types.contains(intent)) score += 30;
            // A comparison can explicitly request both categories.
            else if (Collections.disjoint(types, intents)) score -= intent.penalty(types);
        }
        log.debug("Product {} relevance score {}", product.id(), score);
        return new Match(product, score);
    }

    public List<ProductDto> find(String message, List<ProductDto> products, List<Long> previous) {
        String normalized = normalize(message);
        if (normalized.isEmpty()) return List.of();
        var query = keywords(message);
        var intents = EnumSet.noneOf(Intent.class);
        for (var intent : Intent.values()) {
            if (!Collections.disjoint(query, intent.queryTerms)) intents.add(intent);
        }
        var budget = BUDGET.matcher(message);
        boolean limited = budget.find();
        BigDecimal max = limited ? new BigDecimal(budget.group(2).replace(',', '.')) : null;
        boolean inclusive = limited && Set.of("max","bis","up to").contains(budget.group(1).toLowerCase(Locale.ROOT));
        var matches = products.stream().map(p -> rank(p, query, intents)).toList();
        boolean direct = matches.stream().anyMatch(m -> m.score() >= MIN_SCORE);
        boolean follow = !direct && !previous.isEmpty() && FOLLOW_UP.matcher(normalized).find();
        boolean general = !direct && !follow && intents.isEmpty()
                && (limited || normalized.matches(".*\\b(products|recommendations|geräte|termékek)\\b.*"));
        Comparator<Match> order = Comparator.comparingInt(Match::score).reversed();
        if (normalized.contains("cheap") || query.contains("günstiger")) {
            order = Comparator.comparing(m -> m.product().price());
        } else if (limited) {
            order = order.thenComparing(m -> m.product().price());
        }
        return matches.stream()
                .filter(m -> m.score() >= MIN_SCORE || general || (follow && previous.contains(m.product().id())))
                .filter(m -> !limited || m.product().price().compareTo(max) < (inclusive ? 1 : 0))
                .sorted(order).limit(settings.getMaxProducts()).map(Match::product).toList();
    }
}
