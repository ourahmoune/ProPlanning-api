package fr.proplanning.api.common;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Créneau horaire. Une fin avant le début signifie « le lendemain ». */
public record TimeSlot(LocalDate date, LocalTime startTime, LocalTime endTime) {

	private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRANCE);
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	public TimeSlot {
		if (startTime.equals(endTime)) {
			throw ApiException.invalid("Le début et la fin doivent être différents.");
		}
	}

	public String longDate() {
		return LONG_DATE.format(date);
	}

	public String hours() {
		return TIME.format(startTime) + "–" + TIME.format(endTime) + (endTime.isBefore(startTime) ? " (+1 j)" : "");
	}
}
