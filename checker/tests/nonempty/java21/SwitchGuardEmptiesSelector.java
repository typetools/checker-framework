// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a guard that empties the selector expression's value invalidates the refinement of the
// selector expression and of the binding variable of each later case.

import java.util.List;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SwitchGuardEmptiesSelector {

  static boolean clear(List<?> l) {
    l.clear();
    return false;
  }

  // A call to this method unrefines its argument, but not the switch temporary variable, which is
  // an alias of the argument.
  @SideEffectsOnly("#1")
  static boolean clearOnly(List<?> l) {
    l.clear();
    return false;
  }

  @SideEffectFree
  static void requireNonEmpty(@NonEmpty List<?> l) {}

  void noGuard(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  void lastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> l when clear(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void middleCase(List<String> xs, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> l when clear(xs) -> {}
      case List<String> l2 when b -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(l2);
      }
      case List<String> last -> {}
    }
  }

  void lastCaseSideEffectsOnly(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> l when clearOnly(xs) -> {}
      case Object last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
      }
    }
  }

  void lastCaseSideEffectsOnlyBinding(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> l when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void middleCaseSideEffectsOnly(List<String> xs, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> l when clearOnly(xs) -> {}
      case List<String> l2 when b -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(l2);
      }
      case List<String> last -> {}
    }
  }

  void sideEffectFreeGuard(List<String> xs, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> l when b -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }
}
