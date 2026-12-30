import java.util.ArrayList;
import java.util.Map;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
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
      // The assignment to `n.next` might change `o.next`, if `n` and `o` alias.
      // :: error: [dereference.of.nullable]
      Object nextOther = o.next.other;
      // :: error: [dereference.of.nullable]
      nextOther.toString();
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
      // assignment to `a.next` might change `b.next`, if `a` and `b` alias.
      // :: error: [dereference.of.nullable]
      Object nextOther = b.next.other;
      // :: error: [dereference.of.nullable]
      nextOther.toString();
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

  // Sets `global` to `other` and returns a non-null value.  The postcondition keeps `global`
  // non-null after a call, so that an expected error is about `global.next`, not about `global`.
  @EnsuresNonNull("global")
  static AssignmentInComparison reassignGlobal(AssignmentInComparison other) {
    global = other;
    return other;
  }

  static void methodCallReassignsGlobalReceiver(AssignmentInComparison other) {
    if (global == null) {
      return;
    }
    // :: warning: [nulltest.redundant]
    if ((global.next = reassignGlobal(other)) != null) {
      // After the assignment, `global.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      global.next.toString();
    }
  }

  static void methodCallReassignsReceiverNoComparison(AssignmentInComparison other) {
    if (global == null) {
      return;
    }
    global.next = reassignGlobal(other);
    // After the assignment, `global.next` is a field of a different object.
    // :: error: [dereference.of.nullable]
    global.next.toString();
  }

  @Nullable Object[] elements = new Object[1];

  static final int ZERO = 0;

  AssignmentInComparison replaceElements() {
    elements = new Object[1];
    return this;
  }

  // Java evaluates `this.elements` before the index, which replaces `this.elements`, so the
  // assignment stores into the old array.
  void targetIndexReplacesArray() {
    this.elements[replaceElements().ZERO] = "value";
    // :: error: [dereference.of.nullable]
    this.elements[ZERO].toString();
  }

  void targetIndexDoesNotReplaceArray() {
    this.elements[AssignmentInComparison.ZERO] = "value";
    this.elements[ZERO].toString();
  }

  static AssignmentInComparison holder = new AssignmentInComparison();

  AssignmentInComparison replaceHolder() {
    holder = new AssignmentInComparison();
    return this;
  }

  // Java calls `replaceHolder()` before it reads the static field `holder`, so the assignment
  // stores into the `next` field of the new holder.  The right-hand side is not an object creation,
  // because Java calls a constructor after it reads `holder`, and the constructor might reassign
  // `holder`.
  void targetQualifierOfStaticFieldReplacesHolder(AssignmentInComparison value) {
    replaceHolder().holder.next = value;
    holder.next.toString();
  }

  static class Cell {
    @Nullable Cell next;

    // Not side-effect-free.
    Cell() {}

    @SideEffectFree
    Cell(int unused) {}
  }

  static @Nullable Cell cell;

  // A constructor that is not side-effect-free might reassign `cell`, as through a static field or
  // an alias, so after the assignment `cell.next` might be a field of a different object.  This is
  // conservative:  this constructor writes nothing, but its declaration does not say so.
  static void objectCreationMightRelocateTarget() {
    if (cell == null) {
      return;
    }
    cell.next = new Cell();
    // :: error: [dereference.of.nullable]
    cell.next.toString();
  }

  // A side-effect-free constructor does not reassign `cell`.
  static void sideEffectFreeObjectCreationKeepsTarget() {
    if (cell == null) {
      return;
    }
    cell.next = new Cell(0);
    cell.next.toString();
  }

  // If `p.next` is `p`, then the assignment stores `v` into `p.next`, after which `p.next.next`
  // denotes `v.next`.
  static void ownWriteRelocatesTarget(AssignmentInComparison p, AssignmentInComparison v) {
    if (p.next != null) {
      p.next.next = v;
      // The assignment might change `p.next`, so the store has no value for it; test it again so
      // that the expected error is about `p.next.next`.
      if (p.next != null) {
        // :: error: [dereference.of.nullable]
        p.next.next.toString();
      }
    }
  }

  // A self-assignment changes no value, even if `p.next` is `p`.
  static void ownWriteOfSelfAssignmentKeepsTarget(AssignmentInComparison p) {
    if (p.next != null && p.next.next != null) {
      p.next.next = p.next.next;
      // The store has no value for `p.next` after an assignment to a field `next`; test it again.
      if (p.next != null) {
        p.next.next.toString();
      }
    }
  }

  // The assignment does not change its receiver `p`.
  static void ownWriteKeepsPlainTarget(AssignmentInComparison p, AssignmentInComparison v) {
    p.next = v;
    p.next.toString();
  }

  // If `matrix[0]` is `matrix`, then the assignment stores `row` into `matrix[0]`, after which
  // `matrix[0][0]` denotes `row[0]`.
  static void ownWriteRelocatesArrayElement(@Nullable Object[][] matrix, @Nullable Object[] row) {
    matrix[0][0] = row;
    // :: error: [dereference.of.nullable]
    matrix[0][0].toString();
  }

  // As above, but the type of `value` does not reveal whether it is an array.
  static void ownWriteOfObjectRelocatesArrayElement(@Nullable Object[][] matrix, Object value) {
    matrix[0][0] = value;
    // :: error: [dereference.of.nullable]
    matrix[0][0].toString();
  }

  // An `Object[][]` cannot hold a `String`, so the assignment does not change `matrix[0]`.
  static void ownWriteOfStringKeepsArrayElement(@Nullable Object[][] matrix, String value) {
    matrix[0][0] = value;
    matrix[0][0].toString();
  }

  // A method call cannot reassign a local receiver.
  static void methodCallLocalReceiver(AssignmentInComparison n, AssignmentInComparison other) {
    // :: warning: [nulltest.redundant]
    if ((n.next = reassignGlobal(other)) != null) {
      n.next.toString();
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
      // Even if `a` and `b` alias, the assignment writes element 0, not element 1.
      b[1].toString();
    }
  }

  static void arrayTargetSameIndex(@Nullable Object[] a, @Nullable Object[] b) {
    if ((a[0] = b[0]) != null) {
      a[0].toString();
      // If `a` and `b` alias, the assignment stores into `b[0]` the value it already has.
      b[0].toString();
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

  static void receiverReassignedInRhsReceiverInstanceOf(
      @Nullable AssignmentInComparison n, AssignmentInComparison o) {
    if (n == null) {
      return;
    }
    if ((n.next = (n = o).other) instanceof AssignmentInComparison) {
      // After the assignment, `n.next` is a field of a different object.
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void receiverReassignedInRhsReceiverDereference(
      @Nullable AssignmentInComparison n, AssignmentInComparison o) {
    if (n == null) {
      return;
    }
    // :: error: [dereference.of.nullable]
    (n.next = (n = o).other).toString();
    // After the assignment, `n.next` is a field of a different object.
    // :: error: [dereference.of.nullable]
    n.next.toString();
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

  @Pure
  static String nonNullString(@Nullable Object o) {
    return "";
  }

  // The right-hand side assigns row 1 of `a`, and the target is in row `0 + 0`, which is a constant
  // expression whose value is 0.  So the right-hand side does not relocate the target.
  static void targetRowAtConstantExpressionRhsAssignsOtherRow(
      @Nullable String[][] a, @Nullable String[] replacement) {
    a[0 + 0][0] = nonNullString(a[1] = replacement);
    a[0 + 0][0].length();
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

  // The assignment writes the `next` field of the original `n`, not of `o`.
  static void receiverReassignedNonNullRhs(AssignmentInComparison n, AssignmentInComparison o) {
    // :: warning: [nulltest.redundant]
    if ((n.next = (n = o)) != null) {
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
  }

  static void receiverReassignedNoComparison(AssignmentInComparison n, AssignmentInComparison o) {
    n.next = (n = o);
    // :: error: [dereference.of.nullable]
    n.next.toString();
  }

  static class ReassigningHolder {
    int index;

    @Nullable Object[] array = new Object[10];

    Object reassignIndex() {
      index++;
      return "";
    }

    // The call in the right-hand side changes the index of the left-hand side.
    void indexReassignedByCall() {
      array[index] = reassignIndex();
      // After the assignment, `array[index]` is a different element of `array`.
      // :: error: [dereference.of.nullable]
      array[index].toString();
    }
  }

  // Java assigns `a[0]`, but after the assignment `a[i]` is `a[1]`.
  static void indexPostfixIncrementedRhs(@Nullable Integer[] a) {
    int i = 0;
    a[i] = i++;
    // :: error: [dereference.of.nullable]
    a[i].intValue();
  }

  static class Holder {
    @Nullable String value;
    final String text = "";
  }

  // The assignment stores a non-null value, so it cannot make `p.value` null even if `p` aliases
  // the original `n`.
  static void receiverReassignedPreservesOtherRefinements(Holder p, Holder n, Holder o) {
    if (p.value != null) {
      n.value = (n = o).text;
      p.value.length();
    }
  }

  static class Document {
    Document current;
    @Nullable String text;

    Document(Document current) {
      this.current = current;
    }
  }

  // The string conversion of `value` calls `value.toString()`.  The checker assumes that every
  // `toString()` method, including an override, is side-effect-free.  Under that assumption, the
  // string conversion does not reassign `d.current`.
  static void plusAssignStringConversionPreservesTarget(Document d, Object value) {
    d.current.text += value;
    d.current.text.length();
  }

  // This method is not side-effect-free, so a call to it might reassign `d.current`.
  static String reassignCurrent(Document d) {
    d.current = new Document(d);
    return "";
  }

  static void enhancedForCallRelocatesTarget(
      Document d, Iterable<Object> items, String value, int key) {
    d.current.text =
        switch (key) {
          default -> {
            for (Object unused : items) {}
            yield value;
          }
        };
    // The loop calls `items.iterator()`, which might reassign `d.current`.
    // :: error: [dereference.of.nullable]
    d.current.text.length();
  }

  static void enhancedForOverArrayPreservesTarget(
      Document d, Object[] items, String value, int key) {
    d.current.text =
        switch (key) {
          default -> {
            for (Object unused : items) {}
            yield value;
          }
        };
    // A loop over an array calls no method.
    d.current.text.length();
  }

  static void tryWithResourcesCloseRelocatesTarget(
      Document d, AutoCloseable resource, String value, int key) {
    d.current.text =
        switch (key) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield value;
          }
        };
    // The try statement calls `resource.close()`, which might reassign `d.current`.
    // :: error: [dereference.of.nullable]
    d.current.text.length();
  }

  static void tryWithoutResourcesPreservesTarget(Document d, String value, int key) {
    d.current.text =
        switch (key) {
          default -> {
            try {
            } finally {
            }
            yield value;
          }
        };
    // A try statement without resources calls no method.
    d.current.text.length();
  }

  static void plusAssignCallRelocatesTarget(Document d) {
    d.current.text += reassignCurrent(d);
    // :: error: [dereference.of.nullable]
    d.current.text.length();
  }

  static void plusAssignCallRelocatesTargetInComparison(Document d) {
    // :: warning: [nulltest.redundant]
    if ((d.current.text += reassignCurrent(d)) != null) {
      // After the assignment, `d.current.text` is a field of a different object.
      // :: error: [dereference.of.nullable]
      d.current.text.length();
    }
  }

  static class Cursor {
    Cursor current;
    @Nullable String value;

    Cursor(Cursor current) {
      this.current = current;
    }

    // Replaces `current`, and ensures that the replacement's `value` is non-null.
    @EnsuresNonNull("this.current.value")
    String move() {
      current = new Cursor(this);
      current.value = "";
      return "";
    }
  }

  // The call might reassign `c.current`, so the assignment might store into a field of a different
  // object than `c.current` afterward.  But the value of that field is non-null either way:  the
  // call ensures it, and the assignment stores a non-null value.
  static void rhsEstablishesValueOfRelocatedTarget(Cursor c) {
    c.current.value = c.move();
    c.current.value.length();
  }

  // A string conversion of a `String` does not call `toString()`.
  static void plusAssignStringNoConversion(Document d, String value) {
    d.current.text += value;
    d.current.text.length();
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

  // Not side-effect-free.
  AssignmentInComparison sideEffectingCall() {
    return this;
  }

  void monotonicFieldBeforeCall() {
    if (mono == sideEffectingCall()) {
      // The call cannot set the `@MonotonicNonNull` field `mono` back to null.
      mono.toString();
    }
  }

  void monotonicFieldBeforeEnhancedFor(Iterable<Object> items, AssignmentInComparison value) {
    if (mono
        == switch (items.hashCode()) {
          default -> {
            for (Object unused : items) {}
            yield value;
          }
        }) {
      // The calls to `iterator()`, `hasNext()`, and `next()` cannot set the `@MonotonicNonNull`
      // field `mono` back to null.
      mono.toString();
    }
  }

  // Sets `mono` to a non-null value, and writes no other location.
  @SideEffectsOnly("this.mono")
  AssignmentInComparison setMono(AssignmentInComparison expected) {
    mono = expected;
    return expected;
  }

  void monotonicFieldBeforeSideEffectsOnlyCall(AssignmentInComparison expected) {
    if (mono == setMono(expected)) {
      // The call might write `mono`, but it cannot set the `@MonotonicNonNull` field back to null.
      mono.toString();
    }
  }

  void nullableFieldBeforeCall() {
    if (next == sideEffectingCall()) {
      // The call might set `next` to null.
      // :: error: [dereference.of.nullable]
      next.toString();
    }
  }

  void monotonicFieldDereferencedBeforeCall(@Nullable AssignmentInComparison x) {
    // :: error: [dereference.of.nullable]
    (x = mono).sideEffectingCall();
    // The call cannot set the `@MonotonicNonNull` field `mono` back to null.
    mono.toString();
  }
}
