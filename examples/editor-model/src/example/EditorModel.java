package example;

import io.aether.model.ValueModel;
import java.util.ArrayList;
import java.util.List;

public final class EditorModel implements ValueModel<EditorModel.State> {
    record State(Editor editor, List<String> timeline, int cursor) {}

    private final boolean invalidateRedo = getClass().getResource("/invalidate-redo") != null;

    public String id() { return "example.text-editor"; }
    public int version() { return 1; }
    public State initial() { return new State(Editor.empty(), List.of(""), 0); }
    public List<String> enabled(State s) { return List.of("type-a", "type-b", "undo", "redo"); }

    public State apply(State s, String action) {
        return switch (action) {
            case "undo" -> new State(s.editor.undo(), s.timeline, Math.max(0, s.cursor - 1));
            case "redo" -> new State(s.editor.redo(), s.timeline, Math.min(s.timeline.size() - 1, s.cursor + 1));
            case "type-a", "type-b" -> {
                String character = action.substring(5);
                var timeline = new ArrayList<>(s.timeline.subList(0, s.cursor + 1));
                timeline.add(timeline.getLast() + character);
                yield new State(s.editor.type(character, invalidateRedo), List.copyOf(timeline), s.cursor + 1);
            }
            default -> throw new IllegalArgumentException(action);
        };
    }

    public String stateKey(State s) {
        return s.cursor + "/" + (s.timeline.size() - s.cursor - 1) + "/" + s.editor.future().size();
    }

    public Check observe(State s) {
        String expected = s.timeline.get(s.cursor);
        String actual = s.editor.text();
        return new Check("editor.visible-text", expected.equals(actual) ? Verdict.PASS : Verdict.FAIL, expected, actual);
    }
}
