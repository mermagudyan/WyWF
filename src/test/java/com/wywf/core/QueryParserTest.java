package com.wywf.core;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.wywf.core.Modifier;

import static org.junit.jupiter.api.Assertions.*;

class QueryParserTest {

    private QueryParser parser;

    @BeforeEach
    void setUp() {
        parser = new QueryParser(new KeywordDictionary());
    }

    @Test
    void emptyInputYieldsEmptyQuery() {
        assertTrue(parser.parse("").isEmpty());
        assertTrue(parser.parse("   ").isEmpty());
        assertTrue(parser.parse(null).isEmpty());
    }

    @Test
    void pureNumericSeedIsNotAQuery() {
        assertFalse(parser.isQuery("123456789"));
        assertTrue(parser.parse("123456789").isEmpty());
        assertNull(parser.parse("123456789").error());
        assertNull(parser.parse("-9223372036854775808").error());
    }

    @Test
    void singleStructure() {
        ParsedQuery q = parser.parse("деревня");
        assertEquals(java.util.List.of("minecraft:village"), q.structures());
        assertTrue(q.biomes().isEmpty());
    }

    @Test
    void ignoresFillerWords() {
        ParsedQuery a = parser.parse("деревня");
        ParsedQuery b = parser.parse("хочу заспавнить меня рядом с деревней пожалуйста");
        assertEquals(a.structures(), b.structures());
    }

    @Test
    void structureAndBiomeCombined() {
        ParsedQuery q = parser.parse("деревня возле теплого океана");
        assertTrue(q.structures().contains("minecraft:village"));
        assertTrue(q.biomes().contains("minecraft:warm_ocean"));
    }

    @Test
    void englishSynonyms() {
        ParsedQuery q = parser.parse("village near warm ocean");
        assertTrue(q.structures().contains("minecraft:village"));
        assertTrue(q.biomes().contains("minecraft:warm_ocean"));
    }

    @Test
    void greedyLongestMatchPrefersMultiWordKeys() {
        ParsedQuery q = parser.parse("темный лес");
        assertTrue(q.biomes().contains("minecraft:dark_forest"));
        assertFalse(q.biomes().contains("minecraft:forest"));
    }

    @Test
    void noDuplicates() {
        ParsedQuery q = parser.parse("деревня деревня village");
        assertEquals(1, q.structures().size());
    }

    @Test
    void primaryTargetPrefersStructure() {
        ParsedQuery q = parser.parse("особняк темный лес");
        assertEquals("minecraft:mansion", q.primaryTarget().orElseThrow());
    }

    @Test
    void spawnOnSandEnglish() {
        ParsedQuery q = parser.parse("spawn on sand");
        assertEquals(java.util.List.of("minecraft:sand"), q.spawns());
    }

    @Test
    void onTheSandBlockEnglish() {
        ParsedQuery q = parser.parse("on the sand block");
        assertEquals(java.util.List.of("minecraft:sand"), q.spawns());
    }

    @Test
    void onTheStoneEnglish() {
        ParsedQuery q = parser.parse("on the stone");
        assertEquals(java.util.List.of("minecraft:stone"), q.spawns());
    }

    @Test
    void russianOnBlockSand() {
        ParsedQuery q = parser.parse("на блоке песок");
        assertEquals(java.util.List.of("minecraft:sand"), q.spawns());
    }

    @Test
    void russianAnySolidBlock() {
        ParsedQuery q = parser.parse("на любых твёрдых блоках");
        assertEquals(java.util.List.of("any_solid"), q.spawns());
    }

    @Test
    void spawnTriggerWithoutBlockIsIgnored() {
        ParsedQuery q = parser.parse("spawn on lava");
        assertTrue(q.spawns().isEmpty());
    }

    @Test
    void sandAloneIsNotASpawnTerm() {
        ParsedQuery q = parser.parse("sand");
        assertTrue(q.spawns().isEmpty());
    }

    @Test
    void spawnBlockCombinesWithOtherTerms() {
        ParsedQuery q = parser.parse("village on sand");
        assertTrue(q.structures().contains("minecraft:village"));
        assertTrue(q.spawns().contains("minecraft:sand"));
    }

    @Test
    void abbreviationSuggestion_mnsn_mansion() {
        KeywordDictionary dict = new KeywordDictionary();
        assertEquals("mansion", dict.findSuggestion("mnsn"));
    }

    @Test
    void abbreviationSuggestion_vllg_village() {
        KeywordDictionary dict = new KeywordDictionary();
        assertEquals("village", dict.findSuggestion("vllg"));
    }

    @Test
    void abbreviationSuggestion_vallage_village() {
        KeywordDictionary dict = new KeywordDictionary();
        assertEquals("village", dict.findSuggestion("vallage"));
    }

    @Test
    void abbreviationSuggestion_dsrt_desert() {
        KeywordDictionary dict = new KeywordDictionary();
        assertEquals("desert", dict.findSuggestion("dsrt"));
    }

    @Test
    void abbreviationSuggestion_dsert_desert() {
        KeywordDictionary dict = new KeywordDictionary();
        assertEquals("desert", dict.findSuggestion("dsert"));
    }

    @Test
    void abbreviationSuggestion_tooShortIgnored() {
        KeywordDictionary dict = new KeywordDictionary();
        assertNull(dict.findSuggestion("a"));
        assertNull(dict.findSuggestion("ab"));
    }

    @Test
    void abbreviationSuggestion_tooManyConsonantsIgnored() {
        KeywordDictionary dict = new KeywordDictionary();
        assertNull(dict.findSuggestion("vldajndakndage"));
    }

    @Test
    void standaloneStructuresDoNotAddBiomeConditions() {
        for (String phrase : java.util.List.of("mansion", "desert pyramid", "swamp hut", "nether fortress", "bastion", "end city")) {
            ParsedQuery plain = parser.parse(phrase);
            ParsedQuery grouped = parser.parse("(" + phrase + ")");
            assertNull(plain.error(), phrase);
            assertNull(grouped.error(), phrase);
            assertEquals(1, plain.structures().size(), phrase);
            assertEquals(plain.structures(), grouped.structures(), phrase);
            assertTrue(plain.biomes().isEmpty(), phrase);
            assertTrue(grouped.biomes().isEmpty(), phrase);
        }
        assertEquals(java.util.List.of("minecraft:end_city"), parser.parse("end city").structures());
    }

    @Test
    void explicitBiomeRemainsPartOfTheQuery() {
        ParsedQuery q = parser.parse("dark forest mansion");
        assertTrue(q.structures().contains("minecraft:mansion"));
        assertTrue(q.biomes().contains("minecraft:dark_forest"));
    }

    @Test
    void allDistanceSpellingsUseTheSameUpperLimit() {
        for (String prefix : java.util.List.of("between 0..4096", "between 0 to 4096", "0..4096", "0 to 4096",
                "0do4096", "within 4096", "exactly 2 within 4096")) {
            var query = parser.parse(prefix + " village");
            assertNull(query.error(), prefix);
            assertTrue(query.ignoredWords().isEmpty(), prefix);
            assertEquals(4096, query.terms().getFirst().betweenMax, prefix);
        }
        for (String prefix : java.util.List.of("between 0..2147483647", "between 0 to 2147483648",
                "0..99999999999999999999999", "0 to 4097", "0do4097", "within 4097", "exactly 2 within 4097",
                "between -1..64", "between 0..-64", "-1..64", "within -1", "between 100..20", "between 0..")) {
            assertNotNull(parser.parse(prefix + " village").error(), prefix);
        }
        assertNotNull(parser.parse("village OR (0..4097 forest)").error());
        assertNotNull(parser.parse("FTP 42 around 0 0 within 16384 step 128: within 4097 village").error());
        assertNull(parser.parse("FTP 42 around 0 0 within 16384 step 128: 0..4096 village").error());
    }

    @Test
    void villageDoesNotAutoAddBiome() {
        ParsedQuery q = parser.parse("village");
        assertTrue(q.structures().contains("minecraft:village"));
        assertTrue(q.biomes().isEmpty());
    }

    @Test
    void danglingModifierNotAppliedToNextWord() {
        ParsedQuery q = parser.parse("near xyz village");
        assertEquals(Modifier.DEFAULT, q.terms().get(0).modifier, () -> q.terms().toString());
    }
}
