import java.util.Map;
import org.checkerframework.checker.nullness.qual.Nullable;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// After a guard that has a side effect, a case label does not refine the right-hand side of a
// selector expression that reassigns a variable that the right-hand side names.
public class KeyForSwitchSelectorReassigns {

  enum Step {
    C(null),
    B(C),
    A(B);

    final Step next;

    @SuppressWarnings("nullness") // `this` is under initialization
    Step(@Nullable Step next) {
      this.next = next == null ? this : next;
    }
  }

  Step saved = Step.A;

  boolean sideEffect() {
    saved = Step.A;
    return false;
  }

  void selectorReassigns(Step x, Map<Step, Object> m) {
    if (m.containsKey(Step.B)) {
      switch (x = (this.saved = x.next)) {
        case Step t when sideEffect() -> {}
        case B -> {
          m.get(x).toString();
          // `x` is now `B`, so `x.next` is `C`.
          // :: error: [dereference.of.nullable]
          m.get(x.next).toString();
        }
        default -> {}
      }
    }
  }

  void selectorDoesNotReassign(Step x, Map<Step, Object> m) {
    if (m.containsKey(Step.B)) {
      Step y;
      switch (y = (this.saved = x.next)) {
        case Step t when sideEffect() -> {}
        case B -> {
          m.get(y).toString();
          m.get(x.next).toString();
        }
        default -> {}
      }
    }
  }
}
