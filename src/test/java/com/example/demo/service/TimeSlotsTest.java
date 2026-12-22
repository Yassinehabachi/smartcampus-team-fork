package com.example.demo.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class TimeSlotsTest {

    @Test
    void normalizesCommonWaysOfWritingASlot() {
        assertThat(TimeSlots.normalize("10:00-12:00")).isEqualTo("10:00-12:00");
        assertThat(TimeSlots.normalize(" 9h00 - 11h30 ")).isEqualTo("09:00-11:30");
        assertThat(TimeSlots.normalize("14:30\u201316:30")).isEqualTo("14:30-16:30");
        assertThat(TimeSlots.normalize("10:00")).isEqualTo("10:00-12:00");
    }

    @Test
    void rejectsUnreadableOrBackwardsSlots() {
        assertThatThrownBy(() -> TimeSlots.normalize(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TimeSlots.normalize("demain matin")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TimeSlots.normalize("12:00-10:00")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TimeSlots.normalize("25:00-26:00")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detectsOverlapsAndAdjacentSlots() {
        assertThat(TimeSlots.overlaps("10:00-12:00", "11:00-13:00")).isTrue();
        assertThat(TimeSlots.overlaps("10:00-12:00", "12:00-14:00")).isFalse();
        assertThat(TimeSlots.overlaps("08:30-10:30", "10:30-12:30")).isFalse();
        assertThat(TimeSlots.overlaps("10:00-12:00", "10:00-12:00")).isTrue();
    }

    @Test
    void readsStartAndEndLabels() {
        assertThat(TimeSlots.startLabel("10h00-12h00")).isEqualTo("10:00");
        assertThat(TimeSlots.endLabel("10h00-12h00")).isEqualTo("12:00");
    }

    @Test
    void parsesDatesStrictly() {
        assertThat(TimeSlots.requireDate("2026-12-23").toString()).isEqualTo("2026-12-23");
        assertThatThrownBy(() -> TimeSlots.requireDate("23/12/2026"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AAAA-MM-JJ");
    }
}
