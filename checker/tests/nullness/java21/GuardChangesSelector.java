import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A guard can change the value of a selector expression after the switch has null-checked it.  So
// the null check of the selector does not refine a selector expression that a guard might change.
// The selectors here are calls to a static @Pure method with no arguments, whose refinement
// survives the side effects of a guard.
public class GuardChangesSelector {

  static @Nullable String string;

  static @Nullable Integer integer;

  @Pure
  static @Nullable String getString() {
    return string;
  }

  @Pure
  static @Nullable Integer getInteger() {
    return integer;
  }

  static boolean clear() {
    string = null;
    integer = null;
    return false;
  }

  void guardChangesSelector() {
    // :: error: [switching.nullable]
    switch (getString()) {
      case String s when clear() -> {}
      default -> {
        // :: error: [dereference.of.nullable]
        getString().length();
      }
    }
  }

  // The switch would otherwise unbox the selector, which refines it to non-null.
  void guardChangesBoxedSelector() {
    // :: error: [switching.nullable]
    switch (getInteger()) {
      case Integer i when clear() -> {}
      default -> {
        // :: error: [dereference.of.nullable]
        getInteger().intValue();
      }
    }
  }

  void noGuard() {
    // :: error: [switching.nullable]
    switch (getString()) {
      case String s -> {
        getString().length();
      }
    }
  }
}
