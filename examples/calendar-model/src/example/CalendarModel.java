package example;

import io.aether.model.ValueModel;
import java.time.LocalDate;
import java.util.List;

/** Cross-checks date arithmetic across a leap day and month and year boundaries. */
public final class CalendarModel implements ValueModel<CalendarModel.State> {
    record State(LocalDate date, long epochDay) {}
    public String id() { return "example.jdk-calendar"; }
    public int version() { return 1; }
    public State initial() { return new State(LocalDate.of(2000, 2, 28), 11015L); }
    public List<String> enabled(State s) { return List.of("next-day", "previous-day", "next-week", "previous-year-span"); }
    public State apply(State s, String action) {
        int days = switch (action) {
            case "next-day" -> 1;
            case "previous-day" -> -1;
            case "next-week" -> 7;
            case "previous-year-span" -> -365;
            default -> throw new IllegalArgumentException(action);
        };
        return new State(s.date.plusDays(days), s.epochDay + days);
    }
    public String stateKey(State s) { return s.date.getMonthValue() + "/" + s.date.getDayOfMonth(); }
    public Check observe(State s) {
        long actual = s.date.toEpochDay();
        return new Check("calendar.epoch-day", actual == s.epochDay ? Verdict.PASS : Verdict.FAIL,
                Long.toString(s.epochDay), Long.toString(actual));
    }
}
