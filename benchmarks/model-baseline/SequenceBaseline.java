import io.aether.model.ValueModel;
import java.util.ArrayList;
import java.util.ServiceLoader;
import java.util.SplittableRandom;

/** Independent sequence generator. Each trial starts fresh and samples enabled actions uniformly. */
public class SequenceBaseline {
    static <S> void measure(ValueModel<S> model, long seed, int budget, int depth) {
        var random = new SplittableRandom(seed);
        int transitions = 0;
        int checked = 0;
        int unknown = 0;
        int trials = 0;
        while (transitions < budget) {
            S state = model.initial();
            trials++;
            int length = random.nextInt(1, depth + 1);
            for (int i = 0; i <= length; i++) {
                var check = model.observe(state);
                if (check.verdict() == ValueModel.Verdict.UNKNOWN) unknown++;
                else checked++;
                if (check.verdict() == ValueModel.Verdict.FAIL) {
                    System.out.printf("%d,%d,%d,%d,%d,%d,%s%n",seed,trials,transitions,checked,unknown,i,"FOUND");
                    return;
                }
                if (transitions == budget || i == length) break;
                var actions = new ArrayList<>(model.enabled(state));
                if (actions.isEmpty()) break;
                actions.sort(String::compareTo);
                state = model.apply(state,actions.get(random.nextInt(actions.size())));
                transitions++;
            }
            if (trials >= budget) break;
        }
        System.out.printf("%d,%d,%d,%d,%d,0,%s%n",seed,trials,transitions,checked,unknown,"BUDGET");
    }

    public static void main(String[] args) {
        var models = ServiceLoader.load(ValueModel.class).stream().toList();
        if (models.size() != 1) throw new IllegalStateException("Expected one provider");
        ValueModel<?> model = models.getFirst().get();
        System.out.println("seed,trials,transitions,checked,unknown,length,stop");
        for (long seed = 0; seed < 10; seed++) measure(model,seed,1000,12);
    }
}
