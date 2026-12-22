package com.example.demo.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lecture, normalisation et comparaison des créneaux "HH:MM-HH:MM".
 *
 * Source unique de vérité : le service de réservation et l'assistant passent par ici,
 * pour qu'un créneau saisi "10h-12h" soit stocké et comparé comme "10:00-12:00".
 */
public final class TimeSlots {

    /** Durée retenue quand l'utilisateur ne donne que l'heure de début (proposition à confirmer). */
    public static final int DEFAULT_DURATION_MINUTES = 120;

    /** "10:00-12:00", "10h-12h", "9h00 - 11h30", "14:30–16:30". */
    private static final Pattern RANGE = Pattern.compile(
            "^(\\d{1,2})(?:[:h.](\\d{2})?)?\\s*[-\\u2013\\u2014]\\s*(\\d{1,2})(?:[:h.](\\d{2})?)?$");

    /** "10:00", "10h", "9h30" : heure de début seule. */
    private static final Pattern START_ONLY =
            Pattern.compile("^(\\d{1,2})(?:[:h.](\\d{2})?)?$");

    private TimeSlots() {
    }

    /** Normalise un créneau. Accepte "10:00-12:00", "10h00-12h00", "10:00" (durée par défaut). */
    public static String normalize(String slot) {
        return normalize(slot, DEFAULT_DURATION_MINUTES);
    }

    public static String normalize(String slot, int defaultDurationMinutes) {
        if (slot == null || slot.isBlank()) {
            throw new IllegalArgumentException("Le créneau est obligatoire, au format HH:MM-HH:MM.");
        }
        String cleaned = slot.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");

        Matcher range = RANGE.matcher(cleaned);
        if (range.matches()) {
            int start = minutes(range.group(1), range.group(2));
            int end = minutes(range.group(3), range.group(4));
            if (end <= start) {
                throw new IllegalArgumentException(
                        "Créneau invalide : l'heure de fin doit être après l'heure de début.");
            }
            return format(start, end);
        }

        Matcher startOnly = START_ONLY.matcher(cleaned);
        if (startOnly.matches()) {
            int start = minutes(startOnly.group(1), startOnly.group(2));
            return format(start, start + defaultDurationMinutes);
        }

        throw new IllegalArgumentException("Créneau invalide : utilisez le format HH:MM-HH:MM.");
    }

    /** Début du créneau en minutes depuis minuit. */
    public static int startMinutes(String slot) {
        String normalized = normalize(slot);
        return Integer.parseInt(normalized.substring(0, 2)) * 60
                + Integer.parseInt(normalized.substring(3, 5));
    }

    /** Fin du créneau en minutes depuis minuit. */
    public static int endMinutes(String slot) {
        String normalized = normalize(slot);
        return Integer.parseInt(normalized.substring(6, 8)) * 60
                + Integer.parseInt(normalized.substring(9, 11));
    }

    /** Deux créneaux se chevauchent dès qu'ils partagent une minute. */
    public static boolean overlaps(String first, String second) {
        return startMinutes(first) < endMinutes(second) && startMinutes(second) < endMinutes(first);
    }

    public static boolean sameSlot(String first, String second) {
        return normalize(first).equals(normalize(second));
    }

    /** "10:00-12:00" -> "10:00". */
    public static String startLabel(String slot) {
        return normalize(slot).substring(0, 5);
    }

    /** "10:00-12:00" -> "12:00". */
    public static String endLabel(String slot) {
        return normalize(slot).substring(6);
    }

    public static LocalDate requireDate(String date) {
        if (date == null || date.isBlank()) {
            throw new IllegalArgumentException("La date est obligatoire (format AAAA-MM-JJ).");
        }
        try {
            return LocalDate.parse(date.trim());
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("Date invalide : utilisez le format AAAA-MM-JJ.");
        }
    }

    private static int minutes(String hours, String minutes) {
        int h = Integer.parseInt(hours);
        int m = minutes == null ? 0 : Integer.parseInt(minutes);
        if (h > 23 || m > 59) {
            throw new IllegalArgumentException("Créneau invalide : heure hors de la journée.");
        }
        return h * 60 + m;
    }

    private static String format(int start, int end) {
        if (end > 24 * 60) {
            throw new IllegalArgumentException("Créneau invalide : le créneau dépasse la journée.");
        }
        return String.format("%02d:%02d-%02d:%02d", start / 60, start % 60, end / 60, end % 60);
    }
}
