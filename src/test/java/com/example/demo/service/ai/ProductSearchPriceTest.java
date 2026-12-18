package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProductSearchPriceTest {
    private static final List<ProductDto> CATALOG = List.of(
            item(1, "Amber Lamp", "Lighting", "1234.50"),
            item(2, "Quartz Cam", "Security", "1234.51"),
            item(3, "Ocean Lamp", "Lighting", "1234.49"),
            item(4, "Solar Hub", "Home hubs", "19.95"));

    private static ProductDto item(long id, String name, String category, String price) {
        return new ProductDto(id, name, "", new BigDecimal(price), category, 1, null);
    }

    private final AIProperties settings = new AIProperties();
    private final ProductSearchService search = new ProductSearchService(settings);

    ProductSearchPriceTest() {
        settings.setMaxProducts(4);
    }

    private List<Long> ids(String question) {
        return search.find(question, CATALOG, List.of()).stream().map(ProductDto::id).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"What is the cheapest product?", "Melyik a legolcsóbb termék?",
            "Was ist das günstigste Produkt?", "Legolcsóbb termékek", "cheapest"})
    void cheapestFirstBeforeLimiting(String question) {
        settings.setMaxProducts(2);
        assertThat(ids(question)).containsExactly(4L, 3L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"What is the most expensive product?", "Melyik a legdrágább termék?",
            "Was ist das teuerste Produkt?", "Die teuersten Produkte", "most expensive"})
    void mostExpensiveFirstBeforeLimiting(String question) {
        settings.setMaxProducts(2);
        assertThat(ids(question)).containsExactly(2L, 1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1234.50", "1234,50", "1234.5", "1,234.50", "1.234,50",
            "1 234,50", "1\u00a0234.50", "1\u202f234,50", "1'234.50"})
    void decimalAndGroupingSeparatorsPreserveExactCents(String amount) {
        assertThat(ids("Products under $" + amount + "?")).containsExactly(4L, 3L);
        assertThat(ids("Products up to $" + amount)).containsExactly(4L, 3L, 1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1,234", "1.234", "1 234"})
    void threeTrailingDigitsAreThousands(String amount) {
        assertThat(ids("Products under $" + amount)).containsExactly(4L);
    }

    @Test
    void repeatedGroupingAndLocalizedBounds() {
        assertThat(ids("Produkte bis 1.234.567,89")).containsExactly(4L, 3L, 1L, 2L);
        assertThat(ids("Products below $1,234,567.89")).containsExactly(4L, 3L, 1L, 2L);
        assertThat(ids("Termékek 1 234,50 dollár alatt")).containsExactly(4L, 3L);
        assertThat(ids("Termékek legfeljebb 1 234,50 USD")).containsExactly(4L, 3L, 1L);
        assertThat(ids("Produkte unter 19,95")).isEmpty();
        assertThat(ids("Products max $19.95")).containsExactly(4L);
    }

    @Test
    void categoryAndBudgetApplyBeforePriceOrdering() {
        assertThat(ids("Most expensive lamps under $1,234.50")).containsExactly(3L);
        assertThat(ids("Most expensive lamps up to $1,234.50")).containsExactly(1L, 3L);
        assertThat(ids("Legolcsóbb lámpa")).containsExactly(3L, 1L);
        assertThat(ids("Cheapest thermostat")).isEmpty();
        assertThat(ids("Cheapest lamp under $20")).isEmpty();
    }

    @Test
    void priceWordsAndAmountAreNotProductNameFilters() {
        var items = List.of(item(1, "Product 100", "Gear", "80"),
                item(2, "Basic", "Gear", "10"), item(3, "Premium", "Gear", "90"));
        assertThat(search.find("Cheapest product under $100", items, List.of()))
                .extracting(ProductDto::id).containsExactly(2L, 1L, 3L);
        assertThat(search.find("Which product has the highest price?", items, List.of(1L, 2L)))
                .extracting(ProductDto::id).containsExactly(3L, 1L, 2L);
    }

    @Test
    void followUpStaysWithinPreviouslySelectedItems() {
        var previous = List.of(3L, 1L);
        assertThat(search.find("Which one is the most expensive?", CATALOG, previous))
                .extracting(ProductDto::id).containsExactly(1L, 3L);
        assertThat(search.find("Which one is cheaper?", CATALOG, previous))
                .extracting(ProductDto::id).containsExactly(3L, 1L);
        assertThat(ids("Which one is cheaper?")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1,234,50", "1.23.456", "1234,5678", "1,23,456.78"})
    void malformedAmountsDoNotSilentlyUseAPrefix(String amount) {
        assertThat(ids("Products under $" + amount)).isEmpty();
    }
}
