// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a guard that empties the selector expression's value invalidates the refinement of the
// selector expression and of the binding variable of each later case.

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.checkerframework.checker.nonempty.qual.EnsuresNonEmpty;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SwitchGuardEmptiesSelector {

  static boolean clear(List<?> l) {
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

  // The store does not unrefine the switch temporary variable, which is an alias of the selector
  // expression, after a side effect on only the selector expression.  The stale refinement of the
  // temporary variable must neither refine a binding variable nor restore the refinement of the
  // selector expression.

  @SideEffectsOnly("#1")
  static boolean clearOnly(List<?> l) {
    l.clear();
    return false;
  }

  void sideEffectsOnlyLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // A side effect on an unrelated variable cannot empty the list that the selector expression, a
  // method call, returned.
  void sideEffectsOnlyUnrelatedMethodCallSelectorLastCase(List<String> other) {
    switch (fresh()) {
      case List<String> first when clearOnly(other) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // An impure method call might empty the list that the selector expression, a method call,
  // returned.
  void impureMethodCallSelectorLastCase(List<String> other) {
    switch (fresh()) {
      case List<String> first when clear(other) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  static @NonEmpty List<String> fresh() {
    List<String> result = new ArrayList<>();
    result.add("");
    return result;
  }

  // A non-void lambda makes the checker analyze the enclosing method again.  The second analysis
  // must not use the selector's value from before the guard.
  void sideEffectsOnlyLastCaseWithLambda(List<String> xs) {
    Supplier<String> f = () -> "";
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void sideEffectsOnlyLastCaseObject(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when clearOnly(xs) -> {}
      // :: error: (argument)
      case Object last -> requireNonEmpty(xs);
    }
  }

  void sideEffectsOnlyMiddleCase(List<String> xs, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> middle when b -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(middle);
      }
      case Object last -> {}
    }
  }

  List<String> field = new ArrayList<>();

  // An impure guard unrefines the switch temporary variable, but a postcondition of the guard
  // refines the selector expression, which still denotes the value that the switch tests.

  @EnsuresNonEmpty("#1")
  static boolean ensure(List<String> l) {
    l.add("");
    return false;
  }

  void postconditionLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when ensure(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // In an assignment selector, a guard cannot reassign the local variable `saved`, so its current
  // value, which reflects the guard's postcondition, refines the binding variable.
  void postconditionAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when ensure(saved) -> {}
      case List<String> last -> {
        requireNonEmpty(saved);
        requireNonEmpty(last);
      }
    }
  }

  // The guard empties `saved` and unrefines it, but not its aliases `xs` and the switch temporary
  // variable.  Their stale refinements must not restore the refinement of `saved`.
  void sideEffectsOnlyAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when clearOnly(saved) -> {}
      case Object last -> {
        // :: error: (argument)
        requireNonEmpty(saved);
      }
    }
  }

  void sideEffectsOnlyAssignmentSelectorRhsLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard might reassign `field`, so the postcondition about `field` does not refine the
  // binding variable.
  void postconditionFieldAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (field = saved = xs) {
      case List<String> first when ensure(field) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  static class LinkedStrings extends ArrayList<String> {
    final LinkedStrings next;

    LinkedStrings(LinkedStrings next) {
      this.next = next;
    }
  }

  // The selector expression reads `x.next` before it assigns `x`.  In the guard, `x.next` denotes a
  // different list than the one that the switch tests, so the postcondition about `x.next` does not
  // refine the binding variable.
  void postconditionReassignedSelectorPartLastCase(LinkedStrings x) {
    LinkedStrings saved;
    switch (x = (saved = x.next)) {
      case LinkedStrings first when ensure(x.next) -> {}
      case LinkedStrings last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The selector expression does not assign `x`, so `x.next` still denotes the tested list.
  void postconditionFinalFieldSelectorPartLastCase(LinkedStrings x) {
    LinkedStrings saved;
    switch (saved = x.next) {
      case LinkedStrings first when ensure(x.next) -> {}
      case LinkedStrings last -> requireNonEmpty(last);
    }
  }

  // The assignment to `x` does not prevent a postcondition about `x` from refining the binding
  // variable.
  void postconditionAssignedVariableLastCase(LinkedStrings x) {
    switch (x = x.next) {
      case LinkedStrings first when ensure(x) -> {}
      case LinkedStrings last -> requireNonEmpty(last);
    }
  }

  // `this` and `EnclosingList.this` denote different lists, so the postcondition about `this` does
  // not refine the binding variable.
  static class EnclosingList extends ArrayList<String> {
    class InnerList extends ArrayList<String> {
      void postconditionInnerInstanceLastCase() {
        switch (EnclosingList.this) {
          case EnclosingList first when ensure(this) -> {}
          case EnclosingList last -> {
            // :: error: (argument)
            requireNonEmpty(last);
          }
        }
      }
    }
  }
}
