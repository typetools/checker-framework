import org.checkerframework.checker.nullness.qual.Nullable;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A case compares its label to the value that the selector expression had when it was evaluated.
// The guard of an earlier case might have reassigned the selector expression since then.
public class SwitchSelectorWrittenByGuard {

  @Nullable String s;

  // Not side-effect-free.
  boolean clear() {
    s = null;
    return false;
  }

  void guardCallsMethod() {
    switch (this.s) {
      case null -> {}
      case String t when clear() -> {}
      case "x" -> {
        // :: error: [dereference.of.nullable]
        this.s.length();
      }
      default -> {}
    }
  }

  void guardAssignsField() {
    switch (this.s) {
      case null -> {}
      case String t when (this.s = null) != null -> {}
      case "x" -> {
        // :: error: [dereference.of.nullable]
        this.s.length();
      }
      default -> {}
    }
  }

  // No guard writes the selector expression.
  void guardWritesNothing(boolean b) {
    switch (this.s) {
      case null -> {}
      case String t when b -> {}
      case "x" -> {
        this.s.length();
      }
      default -> {}
    }
  }
}
