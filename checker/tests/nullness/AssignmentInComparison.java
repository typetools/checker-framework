import java.util.ArrayList;
import java.util.Map;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A comparison of an assignment refines only the sides that have the assigned value afterward.
public class AssignmentInComparison {

  @Nullable AssignmentInComparison next;

  @Nullable AssignmentInComparison other;

  static @Nullable AssignmentInComparison global;

  @MonotonicNonNull AssignmentInComparison mono;

  static @MonotonicNonNull AssignmentInComparison monoGlobal;

  @Pure
  @Nullable AssignmentInComparison getNext() {
    return next;
  }

  @Pure
  static @Nullable AssignmentInComparison id(@Nullable AssignmentInComparison n) {
    return n;
  }

  static void localTarget(@Nullable AssignmentInComparison n) {
    if (n == null) {
      return;
    }
    if ((n = n.next) != null) {
      n.toString();
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void parenthesizedLocalTarget(@Nullable AssignmentInComparison n) {
    if (n == null) {
      return;
    }
    if (((n) = n.next) != null) {
      n.toString();
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void otherOperandReassignsReceiver(AssignmentInComparison n, AssignmentInComparison o) {
    if (n.next == (n = o)) {
      // The left operand is the `next` field of the old `n`, but `n.next` is now `o.next`.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void assignmentInLeftOperand(
      @Nullable AssignmentInComparison n, AssignmentInComparison o) {
    if ((n = o) == n.next) {
      // The right operand is evaluated after the assignment.
      n.next.toString();
    }
  }

  static void localTargetFieldRhs(@Nullable AssignmentInComparison m, AssignmentInComparison n) {
    if ((m = n.next) != null) {
      m.toString();
      n.next.toString();
    }
  }

  static void fieldTarget(AssignmentInComparison n, AssignmentInComparison o) {
    if ((n.next = o.other) != null) {
      n.next.toString();
      // The assignment to `n.next` does not change `o.other`, which is a different field.
      o.other.toString();
    }
  }

  static void fieldTargetSameField(AssignmentInComparison n, AssignmentInComparison o) {
    if ((n.next = o.next) != null) {
      n.next.toString();
      // If `n` and `o` alias, the assignment stores into `o.next` the value it already has.
      o.next.toString();
    }
  }

  static void fieldTargetChangesRhsReceiver(AssignmentInComparison n, AssignmentInComparison o) {
    if (o.next == null) {
      return;
    }
    if ((n.next = o.next.other) != null) {
      n.next.toString();
      // The assignment to `n.next` might change `o.next`, if `n` and `o` alias.  Then `o.next` is
      // non-null, but `o.next.other` might be null.
      if (o.next != null) {
        // :: error: [dereference.of.nullable]
        o.next.other.toString();
      }
    }
  }

  static class Box<T> {
    @Nullable Box<?> next;
    @Nullable Box<?> other;
  }

  static void fieldTargetChangesRhsReceiverGeneric(
      Box<? extends Number> a, Box<? super Integer> b) {
    if (b.next == null) {
      return;
    }
    if ((a.next = b.next.other) != null) {
      a.next.toString();
      // Neither receiver type is a subtype of the other, but a `Box<Integer>` can be both. The
      // assignment to `a.next` might change `b.next`, if `a` and `b` alias.  Then `b.next` is
      // non-null, but `b.next.other` might be null.
      if (b.next != null) {
        // :: error: [dereference.of.nullable]
        b.next.other.toString();
      }
    }
  }

  static void fieldTargetMethodCallRhs(AssignmentInComparison n, AssignmentInComparison o) {
    if ((n.next = o.getNext()) != null) {
      n.next.toString();
      // The assignment to `n.next` might change the result of `o.getNext()`.
      // :: error: [dereference.of.nullable]
      o.getNext().toString();
    }
  }

  static void staticFieldRhs(AssignmentInComparison n) {
    if ((n.next = global) != null) {
      n.next.toString();
      global.toString();
    }
  }

  static class Base {
    static @Nullable AssignmentInComparison current;
  }

  static class Left extends Base {}

  static class Right extends Base {}

  static void staticFieldThroughSiblingSubclasses() {
    if (Right.current == null) {
      return;
    }
    if ((Left.current = Right.current.next) != null) {
      // `Left.current` and `Right.current` are the same field, so after the assignment
      // `Right.current.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      Right.current.next.toString();
    }
  }

  static void anonymousClassInitializerReassignsReceiver(AssignmentInComparison other) {
    if (global == null) {
      return;
    }
    if ((global.next =
            id(
                new AssignmentInComparison() {
                  {
                    global = other;
                  }
                }))
        != null) {
      // After the assignment, `global.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      global.next.toString();
    }
  }

  static void anonymousClassFieldInitializerReassignsReceiver(AssignmentInComparison other) {
    if (global == null) {
      return;
    }
    if ((global.next =
            id(
                new AssignmentInComparison() {
                  @Nullable Object f = (global = other);
                }))
        != null) {
      // After the assignment, `global.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      global.next.toString();
    }
  }

  static void anonymousClassInitializerCallsMethod(AssignmentInComparison replacement) {
    if (global == null) {
      return;
    }
    if ((global.next =
            id(
                new AssignmentInComparison() {
                  {
                    helper(replacement);
                  }

                  static void helper(AssignmentInComparison r) {
                    global = r;
                  }
                }))
        != null) {
      // After the assignment, `global.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      global.next.toString();
    }
  }

  @Nullable AssignmentInComparison advance(AssignmentInComparison o) {
    mono = new AssignmentInComparison();
    return o;
  }

  void methodCallReassignsReceiver(AssignmentInComparison o) {
    if (mono == null) {
      return;
    }
    if ((mono.next = advance(o)) != null) {
      // After the assignment, `mono.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      mono.next.toString();
    }
  }

  static <T> @Nullable T call(Supplier<T> s) {
    return s.get();
  }

  static void lambdaReassignsReceiver(AssignmentInComparison other, AssignmentInComparison o) {
    if (monoGlobal == null) {
      return;
    }
    if ((monoGlobal.next =
            call(() -> {
              monoGlobal = other;
              return o;
            }))
        != null) {
      // After the assignment, `monoGlobal.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      monoGlobal.next.toString();
    }
  }

  void chainOfFieldTargets(@Nullable AssignmentInComparison o) {
    if ((this.next = this.other = o) != null) {
      this.next.toString();
      this.other.toString();
      o.toString();
    }
  }

  static void arrayTarget(@Nullable Object[] a, @Nullable Object[] b) {
    if ((a[0] = b[1]) != null) {
      a[0].toString();
      // If `a` and `b` alias, the assignment stores into `b[1]` the value it already has.
      b[1].toString();
    }
  }

  static void fieldTargetLocalRhs(AssignmentInComparison n, @Nullable AssignmentInComparison o) {
    if ((n.next = o) != null) {
      n.next.toString();
      o.toString();
    }
  }

  static void receiverReassigned(
      @Nullable AssignmentInComparison n, @Nullable AssignmentInComparison o) {
    if (n == null) {
      return;
    }
    if ((n.next = (n = o)) != null) {
      n.toString();
      o.toString();
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void receiverReassignedParenthesized(
      @Nullable AssignmentInComparison n, @Nullable AssignmentInComparison o) {
    if (n == null) {
      return;
    }
    if ((n.next = ((n) = o)) != null) {
      n.toString();
      o.toString();
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void receiverReassignedInRhsReceiver(
      @Nullable AssignmentInComparison n, AssignmentInComparison o) {
    if (n == null) {
      return;
    }
    if ((n.next = (n = o).other) != null) {
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void receiverReassignedInArgument(
      @Nullable AssignmentInComparison n, AssignmentInComparison o) {
    if (n == null) {
      return;
    }
    if ((n.next = id(n = o)) != null) {
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void indexIncrementedInRhs(@Nullable Object[] a, int i, Object o) {
    if ((a[i] = id2(i++, o)) != null) {
      // After the assignment, `a[i]` is a different element of `a`.
      // :: error: [dereference.of.nullable]
      a[i].toString();
    }
  }

  // Not side-effect-free.
  static @Nullable Object impureId(@Nullable Object o) {
    return o;
  }

  static void boxedIndexImpureRhs(@Nullable Object[] a, Integer i, @Nullable Object o) {
    if ((a[i] = impureId(o)) != null) {
      // The CFG represents the boxed index as `i.intValue()`.  The call to `impureId` does not
      // change it, because it depends only on the local variable `i`, and an `Integer` is
      // immutable.
      a[i].toString();
    }
  }

  static <T extends Integer> void typeVariableBoxedIndexImpureRhs(
      @Nullable Object[] a, T i, @Nullable Object o) {
    if ((a[i] = impureId(o)) != null) {
      // The CFG represents the index as `i.intValue()`.  As for an `Integer` index, the call to
      // `impureId` does not change it, because a value of type `T` is an `Integer`.
      a[i].toString();
    }
  }

  static void boxedIndexReassignedInRhs(
      @Nullable Object[] a, Integer i, Integer j, @Nullable Object o) {
    if ((a[i] = id2(i = j, o)) != null) {
      // After the assignment, `a[i]` is a different element of `a`.
      // :: error: [dereference.of.nullable]
      a[i].toString();
    }
  }

  static void arrayTargetWithAssignmentInIndex(@Nullable Object[] a, int i, @Nullable Object o) {
    if ((a[i = 0] = o) != null) {
      // The assignment to an element of `a` does not change the local variable `o`.
      o.toString();
    }
  }

  static void assignmentInTargetIndexBeforeRhs(@Nullable Object[] a, @Nullable Object[] b, int i) {
    if ((a[i = 0] = b[i]) != null) {
      // `b[i]` is evaluated after `i = 0`, so it has the assigned value.
      b[i].toString();
    }
  }

  static void fieldTargetWithAssignmentInReceiver(
      AssignmentInComparison n, AssignmentInComparison m, @Nullable AssignmentInComparison o) {
    if (((n = m).next = o) != null) {
      // The assignment to a `next` field does not change the local variable `o`.
      o.toString();
    }
  }

  @Pure
  static @Nullable Object id2(int i, @Nullable Object o) {
    return o;
  }

  static <T> void arrayTargetTypeVariable(@Nullable T[] ts, @Nullable T[][] ss) {
    if ((ts[0] = ss[0][0]) != null) {
      ts[0].toString();
      // The assignment to `ts[0]` might change `ss[0]`, if `ts` and `ss` alias.
      // :: error: [dereference.of.nullable]
      ss[0][0].toString();
    }
  }

  // Side-effect-free, so that a test of an aliased write in an argument does not depend on the
  // writes of the call.
  @Pure
  static Object nonNull(@Nullable Object o) {
    return "";
  }

  // The right operand assigns `x` after the left operand reads it, so the comparison says nothing
  // about the new value of `x`.
  void assignmentInRightOperand(@Nullable Object x) {
    if (x == nonNull(x = null)) {
      // :: error: [dereference.of.nullable]
      x.toString();
    }
  }

  void assignmentInParenthesizedRightOperand(@Nullable Object x) {
    if ((x) == (nonNull(x = null))) {
      // :: error: [dereference.of.nullable]
      x.toString();
    }
  }

  void fieldAssignmentInRightOperand(AssignmentInComparison n) {
    if (n.next == nonNull(n.next = null)) {
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  void aliasedFieldAssignmentInRightOperand(AssignmentInComparison n, AssignmentInComparison o) {
    // If `n` and `o` alias, the right operand assigns `n.next`.
    if (n.next == nonNull(o.next = null)) {
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  void aliasedArrayAssignmentInRightOperand(@Nullable Object[] a, @Nullable Object[] b) {
    // If `a` and `b` alias, the right operand assigns `a[0]`.
    if (a[0] == nonNull(b[0] = null)) {
      // :: error: [dereference.of.nullable]
      a[0].toString();
    }
  }

  // An `Integer[]` is both a `Number[]` and a `Comparable<?>[]`, so `a` and `b` might alias, and
  // the
  // right operand might assign `a[0]`.
  void interfaceArrayAssignmentInRightOperand(@Nullable Number[] a, @Nullable Comparable<?>[] b) {
    if (a[0] == nonNull(b[0] = null)) {
      // :: error: [dereference.of.nullable]
      a[0].toString();
    }
  }

  // Even if `a` and `b` alias, the right operand assigns a different element than `a[0]`.
  void arrayAssignmentAtDifferentIndexInRightOperand(@Nullable Object[] a, @Nullable Object[] b) {
    if (a[0] == nonNull(b[1] = null)) {
      a[0].toString();
    }
  }

  // The index `(byte) 1` is a constant expression whose value is 1.
  void arrayAssignmentAtDifferentCastIndexInRightOperand(
      @Nullable Object[] a, @Nullable Object[] b) {
    if (a[0] == nonNull(b[(byte) 1] = null)) {
      a[0].toString();
    }
  }

  // The read index `0 + 0` is a constant expression whose value is 0.
  void arrayAssignmentAtDifferentCastIndexReadAtConstantExpression(
      @Nullable Object[] a, @Nullable Object[] b) {
    if (a[0 + 0] == nonNull(b[(byte) 1] = null)) {
      a[0 + 0].toString();
    }
  }

  // The right operand assigns row 1 of `a`, and the left operand reads row `0 + 0`, which is a
  // constant expression whose value is 0.
  void rowAssignmentReadAtNestedConstantExpression(
      @Nullable Object[][] a, @Nullable Object[] replacement) {
    if (a[0 + 0][0] == nonNull(a[1] = replacement)) {
      a[0 + 0][0].toString();
    }
  }

  // The right operand assigns element 1 of `a`, and the left operand reads a field of element `0 +
  // 0`, which is a constant expression whose value is 0.
  void elementAssignmentReadFieldAtConstantExpression(
      AssignmentInComparison[] a, AssignmentInComparison replacement) {
    if (a[0 + 0].next == nonNull(a[1] = replacement)) {
      a[0 + 0].next.toString();
    }
  }

  void distinctConstantIndexAssignmentInRightOperand(@Nullable Object[] a, Object value) {
    // The right operand assigns `a[1]`, which is a different element than `a[0]`.
    if (a[0] == (a[1] = value)) {
      a[0].toString();
    }
  }

  // The left operand assigns `x` before the right operand reads it, so refining `x` is sound.
  void assignmentInLeftOperand(@Nullable Object x) {
    if (nonNull(x = null) == x) {
      x.toString();
    }
  }

  @Nullable String f;

  // Sets `f` to null and returns its old value, or a non-null value.
  String reset() {
    String result = (f == null) ? "" : f;
    f = null;
    return result;
  }

  @Pure
  String constant() {
    return "";
  }

  // The right operand calls a method that might change `f` after the left operand reads it.
  void methodWithSideEffectsInRightOperand() {
    if (f == reset()) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  // A method call cannot change a local variable.
  void methodWithSideEffectsInRightOperandLocal(@Nullable String s) {
    if (s == reset()) {
      s.toString();
    }
  }

  // A side-effect-free call in the right operand does not change `f`.
  void sideEffectFreeCallInRightOperand() {
    if (f == constant()) {
      f.toString();
    }
  }

  // The loop in the right operand calls `items.iterator()`, which might change `f`.
  void enhancedForInRightOperand(Iterable<Object> items, String value) {
    if (f
        == switch (value.length()) {
          default -> {
            for (Object unused : items) {}
            yield value;
          }
        }) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  // A loop over an array calls no method.
  void enhancedForOverArrayInRightOperand(Object[] items, String value) {
    if (f
        == switch (value.length()) {
          default -> {
            for (Object unused : items) {}
            yield value;
          }
        }) {
      f.toString();
    }
  }

  // The try statement in the right operand calls `resource.close()`, which might change `f`.
  void tryWithResourcesInRightOperand(AutoCloseable resource, String value) {
    if (f
        == switch (value.length()) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield value;
          }
        }) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  static class CountingResource implements AutoCloseable {
    int count;

    @Override
    @SideEffectsOnly("this.count")
    public void close() {
      count++;
    }
  }

  static class ResettingResource implements AutoCloseable {
    AssignmentInComparison owner;

    ResettingResource(AssignmentInComparison owner) {
      this.owner = owner;
    }

    @Override
    @SideEffectsOnly("this.owner.f")
    public void close() {
      owner.f = null;
    }
  }

  // `resource.close()` writes only `resource.count`.
  void tryWithSideEffectsOnlyResourceInRightOperand(CountingResource resource, String value) {
    if (f
        == switch (value.length()) {
          default -> {
            try (resource) {}
            yield value;
          }
        }) {
      f.toString();
    }
  }

  // `r.close()` writes only `r.count`.
  void tryWithSideEffectsOnlyVariableInRightOperand(CountingResource resource, String value) {
    if (f
        == switch (value.length()) {
          default -> {
            try (CountingResource r = resource) {}
            yield value;
          }
        }) {
      f.toString();
    }
  }

  // `resource.close()` writes `resource.owner.f`, which might be `this.f`.
  void tryWithSideEffectsOnlyResourceWritesOperand(ResettingResource resource, String value) {
    if (f
        == switch (value.length()) {
          default -> {
            try (resource) {}
            yield value;
          }
        }) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  // Java does not call `close()` on a resource that is null.
  void tryWithNullResourceInRightOperand(String value) {
    if (f
        == switch (value.length()) {
          default -> {
            try (@Nullable AutoCloseable resource = null) {
            } catch (Exception e) {
            }
            yield value;
          }
        }) {
      f.toString();
    }
  }

  static void annotationArgumentInRhs(
      @Nullable Object o, @Nullable Object p, Map<String, Object> m) {
    // The annotation argument `"m"` is not an assignment to a variable.
    if ((o = new ArrayList<@KeyFor("m") String>()) == p) {
      p.toString();
    }
  }
}
