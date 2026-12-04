package io.kbserver.docs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class RelationPropertiesTest {

    @Test
    void blankAndReservedEntriesAreDropped() {
        // as bound from "capability , ,relations,Names,actors,capability": stripped, no blanks, no
        // reserved keys (in any case), no duplicates, order kept
        RelationProperties properties = new RelationProperties(
                Arrays.asList(" capability ", "", "  ", null, "relations", "Names", "actors", "capability"));
        assertThat(properties.keys()).containsExactly("capability", "actors");
    }

    @Test
    void keysAreCaseSensitiveLikeFrontMatterKeys() {
        assertThat(new RelationProperties(List.of("Owner", "owner")).keys()).containsExactly("Owner", "owner");
    }

    @Test
    void nothingConfiguredMeansNoKeys() {
        assertThat(new RelationProperties(null).keys()).isEmpty();
        assertThat(new RelationProperties(List.of("")).keys()).isEmpty();
        assertThat(RelationProperties.none().keys()).isEmpty();
    }
}
