import io.aether.model.ValueModel;
import java.util.List;

/** A faulty provider used only by the packaged CLI acceptance test. */
public final class LifecycleProbe implements ValueModel<Integer> {
    private static int instances;
    private final int instance = ++instances;
    private int reads;
    public String id() { return "lifecycle-probe"; }
    public int version() { return 1; }
    public Integer initial() { return 0; }
    public List<String> enabled(Integer state) { return List.of(); }
    public Integer apply(Integer state,String action) { throw new IllegalArgumentException(action); }
    public String stateKey(Integer state) { return "initial"; }
    public Check observe(Integer state) {
        if (getClass().getResource("/stall") != null) {
            for (;;) java.util.concurrent.locks.LockSupport.parkNanos(1_000_000_000L);
        }
        if (getClass().getResource("/identity") != null)
            return new Check("visible",instance%2==1 ? Verdict.FAIL : Verdict.PASS,"consistent","instance");
        if (getClass().getResource("/early") != null) Runtime.getRuntime().halt(0);
        if (getClass().getResource("/abort") != null) Runtime.getRuntime().halt(77);
        return new Check("visible",++reads==1 ? Verdict.FAIL : Verdict.PASS,"consistent","initial");
    }
}
