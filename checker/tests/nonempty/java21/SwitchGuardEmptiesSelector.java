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

  // The guard might empty the list before it throws an exception.
  void exceptionHandler(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    try {
      switch (xs) {
        case List<String> l when clear(xs) -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      // :: error: (argument)
      requireNonEmpty(xs);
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

  // A record whose accessor empties the list.  A record pattern calls the accessor, but the CFG
  // does not represent the call, so the analysis applies the accessor's side effects at the
  // instanceof that contains the record pattern.
  record Clearing(List<?> items) {
    public List<?> items() {
      items.clear();
      return items;
    }
  }

  // A record whose accessor has no side effect.
  record PureItems(List<?> items) {
    @SideEffectFree
    public List<?> items() {
      return items;
    }
  }

  void recordPatternInGuard(List<String> xs, Clearing r) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when r instanceof Clearing(var items) && items == null -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void recordPatternInGuardMiddleCase(List<String> xs, Clearing r, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when r instanceof Clearing(var items) && items == null -> {}
      case List<String> l2 when b -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(l2);
      }
      case List<String> last -> {}
    }
  }

  // The accessor might empty the list, but if the guard is false, then `ensure(xs)` ran afterward.
  void recordPatternThenPostconditionInGuard(List<String> xs, Clearing r) {
    switch (xs) {
      case List<String> first
          when (r instanceof Clearing(var items) && items == null) || ensure(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // The accessor might empty the list after `ensure(xs)` makes it non-empty.
  void postconditionThenRecordPatternInGuard(List<String> xs, Clearing r) {
    switch (xs) {
      case List<String> first
          when ensure(xs) || (r instanceof Clearing(var items) && items == null) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // A record pattern in an instanceof outside a switch also applies the accessor's side effects.
  void recordPatternInInstanceof(List<String> xs, Object o) {
    if (xs.isEmpty()) {
      return;
    }
    if (o instanceof Clearing(var items)) {
      // :: error: (argument)
      requireNonEmpty(xs);
    }
    // :: error: (argument)
    requireNonEmpty(xs);
  }

  // A record pattern nested in another record pattern invokes the nested record's accessors.
  record Wrapper(Object inner) {}

  void nestedRecordPatternInInstanceof(List<String> xs, Object o) {
    if (xs.isEmpty()) {
      return;
    }
    if (o instanceof Wrapper(Clearing(var items))) {
      // :: error: (argument)
      requireNonEmpty(xs);
    }
  }

  void sideEffectFreeRecordPatternInInstanceof(List<String> xs, Object o) {
    if (xs.isEmpty()) {
      return;
    }
    if (o instanceof PureItems(var items)) {
      requireNonEmpty(xs);
    }
    requireNonEmpty(xs);
  }

  void sideEffectFreeRecordPatternInGuard(List<String> xs, PureItems r) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when r instanceof PureItems(var items) && items == null -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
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

  // A class whose constructor empties the list.  As for Clearing, the test does not check `xs`.
  static class Clearer {
    Clearer(List<?> l) {
      l.clear();
    }
  }

  void constructorInGuard(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when new Clearer(xs) == null -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // A class whose toString() empties the list.  String concatenation calls toString(), but the CFG
  // does not represent the call.  As for Clearing, the test does not check `xs`.
  static class ClearingMarker {
    List<?> l;

    ClearingMarker(List<?> l) {
      this.l = l;
    }

    @Override
    public String toString() {
      l.clear();
      return "";
    }
  }

  void stringConcatenationInGuard(List<String> xs, ClearingMarker marker) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when ("" + marker) == null -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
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

  // A side effect on only a different list does not unrefine a local selector, which still denotes
  // the value that the switch tests, so its refinement refines the binding variable.
  void sideEffectsOnlyOtherListLastCase(List<String> xs, List<String> other) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when clearOnly(other) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // The binding variable `first` is an alias of the selector expression and of the switch temporary
  // variable, so a side effect on only `first` unrefines them as well.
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

  // The guard might empty the list, through an alias of the selector expression, before the guard
  // throws an exception.
  void sideEffectsOnlyBindingVariableExceptionHandler(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    try {
      switch (xs) {
        case List<String> first when clearOnly(first) -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      // :: error: (argument)
      requireNonEmpty(xs);
    }
  }

  // The same, but the alias is the target of an assignment in the selector expression.
  void sideEffectsOnlyAssignmentSelectorExceptionHandler(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    try {
      switch (saved = xs) {
        case List<String> first when clearOnly(saved) -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      // :: error: (argument)
      requireNonEmpty(xs);
    }
  }

  // The guard cannot empty the selector expression's list, even if the guard throws an exception.
  void sideEffectsOnlyOtherListExceptionHandler(List<String> xs, List<String> other) {
    if (xs.isEmpty()) {
      return;
    }
    try {
      switch (xs) {
        case List<String> first when clearOnly(other) -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      requireNonEmpty(xs);
    }
  }

  // A side effect on only the selector expression unrefines the binding variable `first`.
  void sideEffectsOnlySelectorUnrefinesBindingVariable(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first
          // :: error: (argument)
          when clearOnly(xs) || isNonEmpty(first) -> {}
      case List<String> last -> {}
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

  @SideEffectsOnly("SwitchGuardEmptiesSelector.staticList")
  static boolean clearStaticList() {
    staticList.clear();
    return false;
  }

  // The selector expression is a call to a static method that returns a static field.  The guard
  // empties the list that the field refers to, which is the list that the call returned.
  void sideEffectsOnlyStaticFieldMethodCallSelectorLastCase() {
    if (getStaticList().isEmpty()) {
      return;
    }
    switch (getStaticList()) {
      case List<String> first when clearStaticList() -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The same, but the guard empties the list through the result of another call to the method.
  void sideEffectsOnlyGetterResultMethodCallSelectorLastCase() {
    if (getStaticList().isEmpty()) {
      return;
    }
    switch (getStaticList()) {
      case List<String> first when clearOnly(getStaticList()) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  @Pure
  static List<String> identity(List<String> l) {
    return l;
  }

  // The same, but the call to the method is nested within the guard's argument.
  void sideEffectsOnlyNestedGetterResultMethodCallSelectorLastCase() {
    switch (getStaticList()) {
      case List<String> first when ensureOnly(first) || clearOnly(identity(getStaticList())) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  @Pure
  static List<String> getStaticListAgain() {
    return staticList;
  }

  // The same, but the guard empties the list through the result of a different method.
  void sideEffectsOnlyOtherGetterResultMethodCallSelectorLastCase() {
    switch (getStaticList()) {
      case List<String> first when ensureOnly(first) || clearOnly(getStaticListAgain()) -> {}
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

  // A guard whose side effect is limited to the selector expression does not unrefine the switch
  // temporary variable, but the guard's postcondition refines the selector expression.  The
  // temporary variable's earlier value does not weaken that postcondition.

  @EnsuresNonEmpty("#1")
  @SideEffectsOnly("#1")
  static boolean ensureOnly(List<String> l) {
    l.add("");
    return false;
  }

  void sideEffectsOnlyPostconditionLastCase(List<String> xs) {
    switch (xs) {
      case List<String> first when ensureOnly(xs) -> {}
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

  // In an assignment selector, `saved` and `xs` are aliases.  The guard empties the list through
  // `saved` and unrefines it, but not the switch temporary variable.  Their stale refinements must
  // neither refine the binding variable nor restore the refinement of `saved`.
  void sideEffectsOnlyAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when clearOnly(saved) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(saved);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The first guard empties the list through `saved`, which makes the refinement of `xs` stale.
  // The second guard makes the list non-empty again through `xs`, so the binding variable of the
  // last case is non-empty.
  void sideEffectsOnlyThenPostconditionAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when clearOnly(saved) -> {}
      case List<String> second when ensureOnly(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // The guard empties the list through `xs`, so the refinements of `saved` and of the switch
  // temporary variable are stale.
  void sideEffectsOnlyRightAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(saved);
        // :: error: (argument)
        requireNonEmpty(last);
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

  // The same, but nothing refines `xs` before the switch, so the switch temporary variable holds
  // `@UnknownNonEmpty`.  That older value must not weaken the guard's fresh postcondition.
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

  // The same, but the selector is not an assignment.
  void sideEffectsOnlyPostconditionUnrefinedLastCase(List<String> xs) {
    switch (xs) {
      case List<String> first when ensureOnly(xs) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the switch is in a `finally` block, which the CFG copies once for each way that
  // the `try` block can exit.  Each copy has its own switch temporary variable.
  void sideEffectsOnlyPostconditionUnrefinedInFinally(List<String> xs, boolean b) {
    try {
      if (b) {
        return;
      }
    } finally {
      switch (xs) {
        case List<String> first when ensureOnly(xs) -> {}
        case List<String> last -> {
          requireNonEmpty(xs);
          requireNonEmpty(last);
        }
      }
    }
  }

  // The guard's argument is the binding variable `first`, an alias of `xs`, so the guard's
  // postcondition refines `xs` and the binding variable of the later case.
  void sideEffectsOnlyPostconditionBindingVariableLastCase(List<String> xs) {
    switch (xs) {
      case List<String> first when ensureOnly(first) -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  static List<String> possiblyEmpty() {
    return new ArrayList<>();
  }

  // The selector expression is a method call, so the guard's postcondition about the binding
  // variable `first` refines no part of the selector expression.  It refines the switch temporary
  // variable, which refines the binding variable of the later case.
  void sideEffectsOnlyPostconditionUnrefinedMethodCallSelectorLastCase() {
    switch (possiblyEmpty()) {
      case List<String> first when ensureOnly(first) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
    switch (fresh()) {
      case List<String> first when ensureOnly(first) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // `ensureOnly(first)` refines the list, and then `clearOnly(first)` empties it.
  void sideEffectsOnlyPostconditionThenClearUnrefinedMethodCallSelectorLastCase() {
    switch (possiblyEmpty()) {
      case List<String> first when ensureOnly(first) || clearOnly(first) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
    switch (fresh()) {
      case List<String> first when ensureOnly(first) || clearOnly(first) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The same, but the two calls are in the guards of different cases.
  void ensureThenClearInLaterCaseMethodCallSelectorLastCase() {
    switch (possiblyEmpty()) {
      case List<String> first when ensureOnly(first) -> {}
      case List<String> second when clearOnly(second) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // `ensureOnly(xs)` refines the list, and then `clearOnly(xs)` empties it.
  void sideEffectsOnlyPostconditionThenClearUnrefinedLastCase(List<String> xs) {
    List<String> saved;
    switch (saved = xs) {
      case List<String> first when ensureOnly(xs) || clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(saved);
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

  // A guard whose only side effect is to change an int field cannot reassign a local variable or
  // empty its list.  So a local selector, or a local variable in an assignment selector, still
  // denotes the value that the switch tests, and its refinement refines the binding variable.

  int count;

  @SideEffectsOnly("this.count")
  int incrementCount() {
    return ++count;
  }

  void unrelatedSideEffectLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when incrementCount() == 0 -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  void unrelatedSideEffectAssignmentSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    List<String> out;
    switch (out = xs) {
      case List<String> first when incrementCount() == 0 -> {}
      case List<String> last -> {
        requireNonEmpty(out);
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

  // A guard of a nested switch empties the list through `inner`, which aliases `outer`, the binding
  // variable of the enclosing switch's case.  That unrefines the enclosing switch's temporary
  // variable as well.
  void nestedSwitchSideEffectsOnlyLastCase() {
    switch (fresh()) {
      case List<String> outer
          when (switch (outer) {
            case List<String> inner when clearOnly(inner) -> true;
            case List<String> ignored -> false;
          }) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // A constructor that is not side-effect-free might empty the list that the switch tests.

  static class Clears {
    Clears(List<?> l) {
      l.clear();
    }
  }

  static class DoesNotClear {
    @SideEffectFree
    DoesNotClear(List<?> l) {}
  }

  void constructorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when new Clears(first) == null -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void constructorFieldSelectorLastCase() {
    if (field.isEmpty()) {
      return;
    }
    switch (field) {
      case List<String> first when new Clears(first) == null -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void sideEffectFreeConstructorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when new DoesNotClear(first) == null -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // The constructor might empty the list, through an alias of the selector expression, before it
  // throws an exception.
  void constructorExceptionHandler(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    try {
      switch (xs) {
        case List<String> first when new Clears(first) == null -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      // :: error: (argument)
      requireNonEmpty(xs);
    }
  }

  // If the selector expression evaluates to `xs`, then the constructor might empty `xs` before it
  // throws an exception.
  void constructorConditionalSelectorExceptionHandler(List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    try {
      switch (b ? xs : ys) {
        case List<String> first when new Clears(first) == null -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      // :: error: (argument)
      requireNonEmpty(xs);
    }
  }

  void sideEffectFreeConstructorExceptionHandler(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    try {
      switch (xs) {
        case List<String> first when new DoesNotClear(first) == null -> {}
        case List<String> last -> {}
      }
    } catch (RuntimeException e) {
      requireNonEmpty(xs);
    }
  }

  // The accessor `items()`, which a record pattern in the guard invokes, might empty the list that
  // the binding variable `first` refers to.
  void recordPatternInGuardUnrefinesBindingVariable(List<String> xs, Clearing r) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when r instanceof Clearing(var items) -> {
        // :: error: (argument)
        requireNonEmpty(first);
      }
      case List<String> last -> {}
    }
  }

  // The selector expression is a conditional expression, so the value that the switch tests might
  // be `xs`, which the guard empties.
  void sideEffectsOnlyConditionalSelectorLastCase(List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard empties `first`, which might be `xs` or `ys`.
  void sideEffectsOnlyBindingVariableConditionalSelectorLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> first when clearOnly(first) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard empties `saved`, which might be `xs` or `ys`.
  void sideEffectsOnlyConditionalAssignmentSelectorLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = b ? xs : ys) {
      case List<String> first when clearOnly(saved) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
      }
    }
  }

  // After the guard, both `xs` and `ys` are non-empty, so the value that the switch tests is
  // non-empty, even though the guard unrefined `saved`.
  void sideEffectsOnlyPostconditionConditionalAssignmentSelectorLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = b ? xs : ys) {
      case List<String> first when ensureOnly(xs) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The guard empties `xs`, which might be the value that the switch tests.
  void sideEffectsOnlyConditionalAssignmentSelectorBranchLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    List<String> saved;
    switch (saved = b ? xs : ys) {
      case List<String> first when clearOnly(xs) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The guard empties `xs`.  The switch does not make `ys` an alias of `xs`, so `ys` remains
  // non-empty.
  void sideEffectsOnlyConditionalSelectorOtherBranch(List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        requireNonEmpty(ys);
      }
    }
  }

  // The guard empties `xs`.  If `b` is false, then the selector expression makes `ys` an alias of
  // `xs`.
  void sideEffectsOnlyAssignmentInConditionalSelector(List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : (ys = xs)) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the other branch is `zs`.  The switch does not make `zs` an alias of `xs`, so
  // `zs` remains non-empty.
  void sideEffectsOnlyAssignmentInConditionalSelectorOtherBranch(
      List<String> xs, List<String> ys, List<String> zs, boolean b) {
    if (xs.isEmpty() || ys.isEmpty() || zs.isEmpty()) {
      return;
    }
    switch (b ? zs : (ys = xs)) {
      case List<String> first when clearOnly(xs) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
        requireNonEmpty(zs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard of the inner switch empties `inner`, which is the same object as `outer` and thus
  // might be `xs` or `ys`.
  void sideEffectsOnlyNestedSwitchConditionalSelectorLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner when clearOnly(inner) -> false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
      }
    }
  }

  // The guard of the inner switch empties `xs`, which might be the same object as `outer`.  The
  // switches do not make `ys` an alias of `xs`, so `ys` remains non-empty.
  void sideEffectsOnlyNestedSwitchConditionalSelectorOtherBranch(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner when clearOnly(xs) -> false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        requireNonEmpty(ys);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard of the inner switch empties `zs`, which might be the same object as `inner`.  Neither
  // switch makes `zs` an alias of `outer`, so `xs` and `ys` remain non-empty.
  void sideEffectsOnlyNestedConditionalSelectorOtherBranch(
      List<String> xs, List<String> ys, List<String> zs, boolean b, boolean c) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> outer
          when switch (c ? outer : zs) {
            case List<String> inner when clearOnly(zs) -> false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(ys);
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the guard that empties `zs` is in a third switch, which tests `inner`.
  void sideEffectsOnlyThreeNestedSwitchesOtherBranch(
      List<String> xs, List<String> ys, List<String> zs, boolean b, boolean c) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> outer
          when switch (c ? outer : zs) {
            case List<String> inner
                when switch (inner) {
                  case List<String> innermost when clearOnly(zs) -> false;
                  case List<String> other -> false;
                } ->
                false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(ys);
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the guard of the third switch empties `innermost`, which might be the same object
  // as `outer` and thus might be `xs` or `ys`.
  void sideEffectsOnlyThreeNestedSwitchesBindingVariable(
      List<String> xs, List<String> ys, List<String> zs, boolean b, boolean c) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> outer
          when switch (c ? outer : zs) {
            case List<String> inner
                when switch (inner) {
                  case List<String> innermost when clearOnly(innermost) -> false;
                  case List<String> other -> false;
                } ->
                false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard of the inner switch empties `inner`, which might be the same object as `outer` and
  // thus might be `xs` or `ys`.
  void sideEffectsOnlyNestedConditionalSelectorBindingVariable(
      List<String> xs, List<String> ys, List<String> zs, boolean b, boolean c) {
    if (xs.isEmpty() || ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> outer
          when switch (c ? outer : zs) {
            case List<String> inner when clearOnly(inner) -> false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(ys);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The guard of the outer switch contains an inner switch on `outer`, which is the same object as
  // `xs`.  The guard of the inner switch empties `inner`, which is that object too.
  void sideEffectsOnlyNestedSwitchLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner when clearOnly(inner) -> false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the body of a case of the inner switch, rather than its guard, empties `inner`.
  void sideEffectsOnlyNestedSwitchBodyLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner -> clearOnly(inner);
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the outer switch's selector expression is a method call.
  void sideEffectsOnlyNestedSwitchBodyMethodCallSelectorLastCase() {
    switch (fresh()) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner -> clearOnly(inner);
          } -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The two switches share only the non-final `field`.  The guard of the inner switch makes `inner`
  // non-empty and then empties `xs`, which is the same object.
  void sideEffectsOnlyNestedSwitchSharedFieldSelector(List<String> xs) {
    switch (field = xs) {
      case List<String> outer
          when switch (field) {
            case List<String> inner when ensureOnly(inner) || clearOnly(xs) -> false;
            case List<String> last -> {
              // :: error: (argument)
              requireNonEmpty(last);
              yield false;
            }
          } -> {}
      case List<String> other -> {}
    }
  }

  // The body of a case of the inner switch makes `inner` non-empty.  `inner` is the same object as
  // `outer` and thus as `xs`.
  void sideEffectsOnlyPostconditionNestedSwitchBody(List<String> xs) {
    switch (xs) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner -> ensureOnly(inner);
          } -> {}
      case List<String> last -> {
        requireNonEmpty(xs);
        requireNonEmpty(last);
      }
    }
  }

  // The same, but the body then empties the list through another alias.
  void sideEffectsOnlyPostconditionThenClearNestedSwitchBody(List<String> xs) {
    switch (xs) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner -> ensureOnly(inner) || clearOnly(outer);
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // The body reassigns `inner`, so making `inner` non-empty says nothing about `xs`.
  void sideEffectsOnlyPostconditionNestedSwitchBodyReassigned(List<String> xs, List<String> other) {
    switch (xs) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner -> {
              inner = other;
              yield ensureOnly(inner);
            }
          } -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  static class Ensures {
    @EnsuresNonEmpty("#1")
    Ensures(List<String> l) {
      l.add("");
    }
  }

  // The constructor's postcondition about `xs` applies to its aliases `outer` and `inner`.
  void constructorPostconditionNestedSwitch(List<String> xs) {
    switch (xs) {
      case List<String> outer
          when switch (outer) {
            case List<String> inner when new Ensures(xs) == null || isNonEmpty(inner) -> false;
            case List<String> other -> false;
          } -> {}
      case List<String> last -> {}
    }
  }

  // A reference cast does not change the value, so the guard's postcondition about `xs` refines the
  // binding variable.
  void sideEffectsOnlyPostconditionCastSelectorLastCase(List<String> xs) {
    switch ((List<String>) xs) {
      case List<String> first when ensureOnly(xs) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  void sideEffectsOnlyCastSelectorLastCase(List<String> xs) {
    if (xs.isEmpty()) {
      return;
    }
    switch ((List<String>) xs) {
      case List<String> first when clearOnly(first) -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  // After the guard, both `xs` and `ys` are non-empty, so the value that the switch tests is
  // non-empty.
  void sideEffectsOnlyPostconditionConditionalSelectorLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    if (ys.isEmpty()) {
      return;
    }
    switch (b ? xs : ys) {
      case List<String> first when ensureOnly(xs) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The guard's postcondition is about `xs`, but the switch might test `ys`.
  void sideEffectsOnlyPostconditionOneBranchLastCase(List<String> xs, List<String> ys, boolean b) {
    switch (b ? xs : ys) {
      case List<String> first when ensureOnly(xs) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The guard empties the list through `field`, which leaves a stale refinement of its alias `xs`.
  void sideEffectsOnlyAssignmentInConditionalSelectorLastCase(
      List<String> xs, List<String> ys, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    if (ys.isEmpty()) {
      return;
    }
    switch (b ? (field = xs) : ys) {
      case List<String> first when clearOnly(field) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The last argument of the constructor is a method call, after which the analysis has two stores.

  @SideEffectFree
  static boolean not(boolean b) {
    return !b;
  }

  static class ClearsWithFlag {
    ClearsWithFlag(List<?> l, boolean b) {
      l.clear();
    }
  }

  static class EnsuresWithFlag {
    @EnsuresNonEmpty("#1")
    EnsuresWithFlag(List<String> l, boolean b) {
      l.add("");
    }
  }

  void constructorMethodCallArgumentLastCase(List<String> xs, boolean b) {
    if (xs.isEmpty()) {
      return;
    }
    switch (xs) {
      case List<String> first when new ClearsWithFlag(first, not(b)) == null -> {}
      case List<String> last -> {
        // :: error: (argument)
        requireNonEmpty(xs);
        // :: error: (argument)
        requireNonEmpty(last);
      }
    }
  }

  void constructorMethodCallArgumentPostcondition(List<String> xs, boolean b) {
    new EnsuresWithFlag(xs, not(b));
    requireNonEmpty(xs);
  }

  // The selector expression is a switch expression that might yield `xs`, which the guard empties.
  void switchExpressionSelectorLastCase(
      @NonEmpty List<String> xs, @NonEmpty List<String> ys, int i) {
    switch (switch (i) {
      case 0 -> xs;
      default -> ys;
    }) {
      case List<String> first when clearOnly(xs) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // The same, but the switch expression is a branch of a conditional expression.
  void switchExpressionInConditionalSelectorLastCase(
      @NonEmpty List<String> xs, @NonEmpty List<String> ys, int i, boolean b) {
    switch (b
        ? ys
        : switch (i) {
          case 0 -> xs;
          default -> ys;
        }) {
      case List<String> first when clearOnly(xs) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(last);
    }
  }

  // Neither branch of the conditional expression is `other`, so the guard does not empty the list
  // that the switch tests.
  void unrelatedConditionalSelectorLastCase(
      @NonEmpty List<String> xs, @NonEmpty List<String> ys, List<String> other, boolean b) {
    switch (b ? xs : ys) {
      case List<String> first when clearOnly(other) -> {}
      case List<String> last -> requireNonEmpty(last);
    }
  }

  static class LinkedStrings extends ArrayList<String> {
    final LinkedStrings next;

    LinkedStrings(LinkedStrings next) {
      this.next = next;
    }
  }

  // The selector expression does not assign `x`, so `x.next` still denotes the tested list.
  void postconditionFinalFieldSelectorPartLastCase(LinkedStrings x) {
    if (x.next.isEmpty()) {
      return;
    }
    LinkedStrings saved;
    switch (saved = x.next) {
      case LinkedStrings first when ensure(x.next) -> {}
      case LinkedStrings last -> requireNonEmpty(last);
    }
  }

  // The assignment to `x` does not prevent a postcondition about its alias `first` from refining
  // `x` and the binding variable of the next case.  (A guard cannot name `x`, which is not
  // effectively final.)
  void sideEffectsOnlyPostconditionAssignedVariableLastCase(LinkedStrings x) {
    switch (x = x.next) {
      case LinkedStrings first when ensureOnly(first) -> {}
      case LinkedStrings last -> {
        requireNonEmpty(x);
        requireNonEmpty(last);
      }
    }
  }

  // After the selector expression assigns `x`, `x.next` is not an alias of `first`, so the
  // postcondition about `first` refines `x` and `saved` but not `x.next`.
  void sideEffectsOnlyPostconditionReassignedSelectorPartLastCase(LinkedStrings x) {
    LinkedStrings saved;
    switch (x = (saved = x.next)) {
      case LinkedStrings first when ensureOnly(first) -> {}
      case LinkedStrings last -> {
        requireNonEmpty(saved);
        requireNonEmpty(last);
        // :: error: (argument)
        requireNonEmpty(x.next);
      }
    }
  }

  // `this` and `Outer.this` denote different lists, so the postcondition about `inner` refines
  // neither `saved` nor `last`.
  static class Outer extends ArrayList<String> {
    class Inner extends ArrayList<String> {
      void sideEffectsOnlyPostconditionInnerInstance() {
        Outer saved;
        switch (saved = Outer.this) {
          case Outer outer
              when switch (this) {
                case Inner inner when ensureOnly(inner) -> false;
                case Inner ignored -> false;
              } -> {}
          case Outer last -> {
            // :: error: (argument)
            requireNonEmpty(saved);
            // :: error: (argument)
            requireNonEmpty(last);
          }
        }
      }
    }
  }

  // Every switch tests `xs`.  The innermost guard changes only `zs`, which is an alias of `inner`
  // only if `inner` is not `xs`.  The analysis must not visit the switches in every order.
  void sideEffectsOnlyDeeplyNestedSwitches(@NonEmpty List<String> xs, List<String> zs, boolean b) {
    switch (xs) {
      case List<String> l1
          when switch (xs) {
            case List<String> l2
                when switch (xs) {
                  case List<String> l3
                      when switch (xs) {
                        case List<String> l4
                            when switch (xs) {
                              case List<String> l5
                                  when switch (xs) {
                                    case List<String> l6
                                        when switch (xs) {
                                          case List<String> l7
                                              when switch (xs) {
                                                case List<String> l8
                                                    when switch (xs) {
                                                      case List<String> l9
                                                          when switch (xs) {
                                                            case List<String> l10
                                                                when switch (b ? xs : zs) {
                                                                  case List<String> inner
                                                                      when clearOnly(zs) ->
                                                                      false;
                                                                  case List<String> o -> false;
                                                                } ->
                                                                false;
                                                            case List<String> o -> false;
                                                          } ->
                                                          false;
                                                      case List<String> o -> false;
                                                    } ->
                                                    false;
                                                case List<String> o -> false;
                                              } ->
                                              false;
                                          case List<String> o -> false;
                                        } ->
                                        false;
                                    case List<String> o -> false;
                                  } ->
                                  false;
                              case List<String> o -> false;
                            } ->
                            false;
                        case List<String> o -> false;
                      } ->
                      false;
                  case List<String> o -> false;
                } ->
                false;
            case List<String> o -> false;
          } -> {}
      case List<String> last -> requireNonEmpty(last);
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
