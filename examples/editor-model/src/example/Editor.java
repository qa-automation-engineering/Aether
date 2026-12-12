package example;

import java.util.ArrayList;
import java.util.List;

/** Tiny persistent editor. Its two stacks are independent of the test oracle's timeline. */
record Editor(String text, List<String> past, List<String> future) {
    static Editor empty() { return new Editor("", List.of(), List.of()); }

    Editor type(String character, boolean invalidateRedo) {
        return new Editor(text + character, push(past, text), invalidateRedo ? List.of() : future);
    }

    Editor undo() {
        if (past.isEmpty()) return this;
        return new Editor(past.getLast(), pop(past), push(future, text));
    }

    Editor redo() {
        if (future.isEmpty()) return this;
        return new Editor(future.getLast(), push(past, text), pop(future));
    }

    private static List<String> push(List<String> items, String item) {
        var copy = new ArrayList<>(items);
        copy.add(item);
        return List.copyOf(copy);
    }

    private static List<String> pop(List<String> items) {
        return items.subList(0, items.size() - 1);
    }
}
