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
import org.checkerframework.dataflow.qual.Pure;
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

  // The binding variable `first` is an alias of the selector expression.
  void sideEffectsOnlyBindingVariableLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when clearOnly(first) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard empties `xs`, so the refinement of its alias `first` is stale.
  void sideEffectsOnlySelectorThenBindingVariable(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      // :: error: (argument)
      case List<String> first when clearOnly(xs) || isNonEmpty(first) -> {}
      case List<String> last -> {}
    }
  }

  // The postcondition about the binding variable `first` applies to its alias `xs`.
  void sideEffectsOnlyPostconditionBindingVariableLastCase(List<String> xs) {
    switch (xs) {
      case List<String> first when ensureOnly(first) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  static @NonEmpty List<String> fresh() {
    List<String> result = new ArrayList<>();
    result.add("");
    return result;
  }

  // The guard cannot change the value that `fresh()` returned.
  void sideEffectsOnlyOtherMethodCallSelectorLastCase(List<String> other) {
    switch (fresh()) {
      case List<String> first when clearOnly(other) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  void sideEffectsOnlyBindingVariableMethodCallSelectorLastCase() {
    switch (fresh()) {
      case List<String> first when clearOnly(first) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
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

  // A field selector might not denote the value that the switch tests after a guard, so its current
  // value cannot reconcile the stale refinement of the switch temporary variable.

  List<String> field = new ArrayList<>();

  void sideEffectsOnlyFieldSelectorLastCase() {
    if (field.isEmpty()) {
      return;
    }
    switch (field) {
      case List<String> first when clearOnly(field) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(field);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void sideEffectsOnlyFieldSelectorMiddleCase(boolean b) {
    if (field.isEmpty()) {
      return;
    }
    switch (field) {
      case List<String> first when clearOnly(field) -> {}
      case List<String> middle when b -> {
        // :: error: (argument)
        requireNonEmpty(middle);
      }
      case Object last -> {}
    }
  }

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

  // `ensure(xs)` refines `xs`, and then `clearOnly(saved)` empties the list and unrefines `saved`
  // but not its alias `xs`.  The stale refinement of `xs` must not refine the binding variable.
  void sideEffectsOnlyAliasAfterPostconditionLastCase(List<String> xs) {
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when ensure(xs) || clearOnly(saved) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the two calls are in the guards of different cases.
  void ensureThenSideEffectsOnlyInLaterCaseAssignmentSelectorLastCase(List<String> xs) {
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when ensure(xs) -> {}
      case List<String> second when clearOnly(saved) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // `clearOnly(saved)` empties the list, and then `ensure(xs)` makes it non-empty again.
  void postconditionAfterSideEffectsOnlyAliasLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when clearOnly(saved) || ensure(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  @SideEffectsOnly("#1")
  @EnsuresNonEmpty("#1")
  static boolean ensureOnly(List<String> l) {
    l.add("");
    return false;
  }

  // The guard changes only `xs`, so the store does not unrefine its aliases.  The analysis
  // unrefines both parts of the selector and the switch temporary variable, and the guard's
  // postcondition refines `xs`.  That fresh refinement also applies to the alias `saved`, so it
  // refines the binding variable.
  void sideEffectsOnlyPostconditionAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when ensureOnly(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(saved);
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the switch temporary variable is not refined before the guard.  Its older, weaker
  // value must not weaken the guard's fresh refinement of the parts of the selector.
  void sideEffectsOnlyPostconditionAssignmentSelectorUnrefinedLastCase(List<String> xs) {
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when ensureOnly(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(saved);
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

  @SideEffectFree
  static boolean isNonEmpty(@NonEmpty List<?> l) {
    return false;
  }

  @EnsuresNonEmpty("field")
  boolean replaceField() {
    field = new ArrayList<>();
    field.add("");
    return false;
  }

  // `replaceField()` replaces `field` and refines it.  Then `clearOnly(saved)` empties the original
  // list, which `field` no longer refers to, so it does not unrefine `field`.
  void replaceFieldThenSideEffectsOnlyAlias() {
    List<String> saved;
    switch (saved = field) {
      case List<String> first when replaceField() || clearOnly(saved) || isNonEmpty(field) -> {}
      case List<String> last -> {}
    }
  }

  // A method call is not a stable alias of `saved`:  it might read mutable state that the guard
  // changed.  So the guard's postcondition about `saved` does not refine `getStaticList()`.

  static List<String> staticList = new ArrayList<>();

  @Pure
  static List<String> getStaticList() {
    return staticList;
  }

  @SideEffectsOnly({"#1", "SwitchGuardEmptiesSelector.staticList"})
  @EnsuresNonEmpty("#1")
  static boolean ensureOnlyAndEmptyStaticList(List<String> l) {
    staticList = new ArrayList<>();
    l.add("");
    return false;
  }

  void methodCallAssignmentSelector() {
    List<String> saved;
    switch (saved = getStaticList()) {
      case List<String> first
          // :: error: (argument)
          when ensureOnlyAndEmptyStaticList(saved) || isNonEmpty(getStaticList()) -> {}
      case List<String> last -> {}
    }
  }
}
