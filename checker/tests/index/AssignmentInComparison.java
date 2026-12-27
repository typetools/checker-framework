import org.checkerframework.checker.index.qual.IndexOrHigh;
import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;

// A comparison of an assignment refines only the sides that have the assigned value afterward.
public class AssignmentInComparison {

  @NonNegative int f;

  int[] arr = new int[0];

  // A field, so that the Less Than Checker does not refine an expression to be less than it.
  @LTLengthOf("arr") int lessThanArrLength;

  @NonNegative int resetArr(int[] c) {
    arr = c;
    return 0;
  }

  int[] setArr(int[] c, int[] d) {
    arr = c;
    return d;
  }

  // Assigning the result to `f` can change the result of the next call.
  @Pure
  @NonNegative int size() {
    return f == 0 ? 1 : 0;
  }

  static void localTarget(@NonNegative int i, @NonNegative int j) {
    if ((i = j) > 0) {
      @Positive int x = i;
      @Positive int y = j;
    }
  }

  static void localTargetMethodCallRhs(@NonNegative int i, AssignmentInComparison n) {
    if ((i = n.size()) > 0) {
      @Positive int x = i;
      @Positive int y = n.size();
    }
  }

  // The right operand assigns `i` after the left operand reads it, so the comparison says nothing
  // about the new value of `i`.
  static void assignmentInRightOperand(@NonNegative int i) {
    if (i > (i = 0)) {
      // :: error: [assignment]
      @Positive int x = i;
    }
  }

  // The right operand assigns `i` after the left operand reads it, so the comparison does not
  // imply that the new value of `i` is less than `i`.
  static void assignmentInRightOperandLessThan(@NonNegative int i) {
    if (i > (i = 0)) {
      // :: error: [assignment]
      @Positive int z = i - i;
    }
  }

  static void assignmentInRightOperandLessThanGTE(@NonNegative int i) {
    if (i - 1 >= (i = 0)) {
      // :: error: [assignment]
      @LessThan("i") int z = i;
    }
  }

  static void fieldTargetMethodCallRhs(AssignmentInComparison n) {
    if ((n.f = n.size()) > 0) {
      @Positive int x = n.f;
      // The assignment to `n.f` might change the result of `n.size()`.
      // :: error: [assignment]
      @Positive int y = n.size();
    }
  }

  static void otherOperandReassignsLeftOperand(@NonNegative int i) {
    if (i > (i = 0)) {
      // `i` is 0, not the value that was compared.
      // :: error: [assignment]
      @Positive int x = i;
    }
  }

  @NonNegative int clearArr() {
    arr = new int[0];
    return 0;
  }

  // The right operand reassigns `arr` after the left operand reads `arr.length`.
  void otherOperandReassignsComparedSequence() {
    int i;
    if (arr.length > (i = clearArr())) {
      // :: error: [array.access.unsafe.high.range]
      int value = arr[i];
    }
  }

  // The condition of the conditional expression is a comparison, but the right operand of the outer
  // comparison still reassigns `arr` after the left operand reads `arr.length`.
  void otherOperandReassignsComparedSequenceNestedComparison(Object p, Object q) {
    int i;
    if ((p == q ? arr.length : arr.length) > (i = clearArr())) {
      // :: error: [array.access.unsafe.high.range]
      int value = arr[i];
    }
  }

  void otherOperandReassignsComparedSequenceSimpleCondition(boolean flag) {
    int i;
    if ((flag ? arr.length : arr.length) > (i = clearArr())) {
      // :: error: [array.access.unsafe.high.range]
      int value = arr[i];
    }
  }

  void nestedComparisonUnchangedSequence(Object p, Object q, @NonNegative int j) {
    int i;
    if ((p == q ? arr.length : arr.length) > (i = j)) {
      int value = arr[i];
    }
  }

  static @LTEqLengthOf("#1") int len(int[] array, int unused) {
    return array.length;
  }

  // A later argument reassigns `a`, which the return type of `len` names, so the result of the call
  // is not related to the length of the new value of `a`.
  static void laterArgumentReassignsDependentReturnBound(int[] a, @NonNegative int i) {
    int j;
    if (len(a, (a = new int[0]).length) > (j = i)) {
      // :: error: [assignment]
      @LTLengthOf("a") int checked = j;
    }
  }

  static void laterArgumentDoesNotReassignDependentReturnBound(int[] a, @NonNegative int i) {
    int j;
    if (len(a, 0) > (j = i)) {
      @LTLengthOf("a") int checked = j;
    }
  }

  // The right operand reassigns `limit`.  The compared value of `limit` is `a.length`, and the
  // right operand does not reassign `a`, so `i < a.length` does hold.
  static void otherOperandReassignsLargerOperand(int[] a, @NonNegative int i) {
    int limit = a.length;
    if (limit > i + (limit = 0)) {
      int value = a[i];
    }
  }

  static void otherOperandReassignsLargerOperandGTE(int[] a, @NonNegative int i) {
    int limit = a.length - 1;
    if (limit >= i + (limit = 0)) {
      int value = a[i];
    }
  }

  // `shrinkArr()` reassigns `arr` after the subtraction reads `arr.length`, so the comparison says
  // nothing about the length of the new `arr`.
  void minuendReassignedBySubtrahend(@NonNegative int i) {
    if (arr.length - shrinkArr() > i) {
      // :: error: [assignment]
      @LTLengthOf("arr") int x = i;
    }
  }

  void minuendUnchangedBySubtrahend(@NonNegative int i) {
    if (arr.length - 1 > i) {
      @LTLengthOf(value = "arr", offset = "1") int x = i;
    }
  }

  // The right operand reassigns the subtrahend `y`.  The comparison implies `old y + 5 < a.length`,
  // but not `new y + 5 < a.length`.
  static void otherOperandReassignsSubtrahend(int[] a, @NonNegative int y) {
    int x = a.length;
    if (x - y > (y = 5)) {
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "5") int z = y;
    }
  }

  // The right operand assigns `k`, so the comparison does not imply that `j + k < a.length` for
  // the new value of `k`.
  static void otherOperandReassignsOffset(@NonNegative int k, @NonNegative int j) {
    int[] a = new int[110];
    if (k < a.length - (j = (k = 100))) {
      // :: error: [array.access.unsafe.high.constant]
      a[j + k] = 0;
    }
  }

  // The right operand assigns `k`, so the comparison does not imply that `j + k < a.length` for
  // the new value of `k`.
  static void otherOperandReassignsAdditionOffset(@NonNegative int k, @NonNegative int n) {
    int[] a = new int[110];
    int j;
    if (k + (j = n) < (k = a.length)) {
      // :: error: [array.access.unsafe.high]
      a[j + k] = 0;
    }
  }

  static void targetSameLen(AssignmentInComparison n, int[] a, int @SameLen("#2") [] b) {
    n.arr = b;
    int @SameLen("a") [] x = n.arr;
  }

  // The assignment writes the `arr` field of the original `n`, not of `other`.
  static void receiverReassignedSameLen(
      AssignmentInComparison n, AssignmentInComparison other, int[] a, int @SameLen("#3") [] b) {
    n.arr = (n = other) == null ? b : b;
    // :: error: [assignment]
    int @SameLen("a") [] x = n.arr;
    int @SameLen("a") [] y = b;
  }

  // The dimension reassigns `h`, so after the assignment `h.arr` is not the created array.
  static void arrayCreationRelocatesTarget(
      AssignmentInComparison h, AssignmentInComparison other, @NonNegative int x) {
    int i;
    h.arr = new int[(i = x) + (h = other).arr.length];
    // :: error: [assignment]
    @LTEqLengthOf("h.arr") int y = i;
  }

  static void otherOperandReassignsOffset(int[] a, int x, int y, int z) {
    if ((x = y) + z < (z = a.length)) {
      // `z` is `a.length`, not the value that was added to `x`.
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "z") int w = x;
    }
  }

  static void offsetUnchanged(int[] a, int x, int y, int z) {
    if ((x = y) + z < a.length) {
      @LTLengthOf(value = "a", offset = "z") int w = x;
      @LTLengthOf(value = "a", offset = "z") int v = y;
    }
  }

  // The right operand reassigns `z`, the offset of `limit`, after the left operand reads `limit`.
  static void greaterOperandOffsetReassigned(
      int[] a, @LTLengthOf(value = "#1", offset = "#3") int limit, int z, int r) {
    int j;
    if (limit > (j = (z = r))) {
      // `z` is `r`, not the offset of `limit`.
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "z") int k = j;
    }
  }

  static void greaterOrEqualOperandOffsetReassigned(
      int[] a, @LTLengthOf(value = "#1", offset = "#3") int limit, int z, int r) {
    int j;
    if (limit >= (j = (z = r))) {
      // `z` is `r`, not the offset of `limit`.
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "z") int k = j;
    }
  }

  @SideEffectFree
  static int choose() {
    return (int) System.nanoTime();
  }

  @Pure
  static int deterministic() {
    return 1;
  }

  static void nondeterministicOffset(int[] a, int x, int y) {
    if ((x = y) + choose() < a.length) {
      // Another call to `choose()` might return a different value than the one added to `x`.
      @LTLengthOf(value = "a", offset = "choose()")
      // :: error: [assignment]
      int w = x;
    }
  }

  static void deterministicOffset(int[] a, int x, int y) {
    if ((x = y) + deterministic() < a.length) {
      @LTLengthOf(value = "a", offset = "deterministic()")
      int w = x;
    }
  }

  static void nondeterministicGreaterOperand(int n) {
    int copy;
    if (choose() > (copy = n)) {
      // Another call to `choose()` might return a different value than the one compared to `copy`.
      // :: error: [assignment]
      @LessThan("choose()") int x = copy;
    }
  }

  static void deterministicGreaterOperand(int n) {
    int copy;
    if (deterministic() > (copy = n)) {
      @LessThan("deterministic()") int x = copy;
    }
  }

  // If `limit` is 33554432.5 and `n` is 33554433, then `f` is 33554432.0f, so the comparison is
  // true, but `n` is not less than `limit`.
  static void roundedToFloatInDoubleComparison(double limit, int n) {
    float f;
    if (limit > (f = n)) {
      // :: error: [assignment]
      @LessThan("limit") int x = n;
    }
  }

  // The right operand contains a `float`, but the `int` value of `copy` converts to `double`
  // exactly, so `copy` has the compared value.
  static void truncatedFloatInDoubleComparison(double limit, float f) {
    int copy;
    if (limit > (copy = (int) f)) {
      @LessThan("limit") int x = copy;
    }
  }

  // `d` holds the value after rounding `n` to a float, which is the compared value.  `n` does not.
  static void doubleTargetOfRoundedIntUpperBound(int[] a, int n) {
    double d;
    float f;
    if (a.length > (d = (f = n))) {
      @LTEqLengthOf("a") int x = (int) d;
      // :: error: [assignment]
      @LTLengthOf("a") int y = n;
    }
  }

  // Evaluating the conditional expression writes nothing, so its value is the compared value.
  static void conditionalGreaterOperand(
      int[] a,
      boolean flag,
      @IndexOrHigh("#1") int x,
      @IndexOrHigh("#1") int y,
      @NonNegative int i) {
    if (i < (flag ? x : y)) {
      int value = a[i];
    }
  }

  @LTLengthOf(value = "this.arr", offset = "-1") int shrink(int[] c) {
    arr = c;
    return arr.length;
  }

  void otherOperandReassignsSequenceOfNotEqual(int[] c, int i) {
    if (this.arr.length != (i = shrink(c))) {
      // `shrink` reassigns `this.arr`, so `i` was compared to the length of a different array.
      // :: error: [assignment]
      @LTLengthOf("this.arr") int x = i;
    }
  }

  // The return type of `shrink` describes the array that `shrink` assigned to `this.arr`.
  void declaredReturnBoundAfterOwnWrite(int[] c, @NonNegative int i) {
    int j;
    if (shrink(c) > (j = i)) {
      @LTLengthOf("this.arr") int x = j;
    }
  }

  void declaredReturnBoundChangedByOtherOperand(int[] c, @NonNegative int i) {
    int j;
    if (shrink(c) > (j = i + resetArr(c))) {
      // `resetArr` reassigns `this.arr` after `shrink` returns.
      // :: error: [assignment]
      @LTLengthOf("this.arr") int x = j;
    }
  }

  @LTEqLengthOf("#1") int lenThenReset(int[] array) {
    arr = new int[0];
    return array.length;
  }

  void ownWriteReassignsArgument(@NonNegative int i) {
    int j;
    if (lenThenReset(this.arr) > (j = i)) {
      // The call reassigns `this.arr` after reading it as an argument.
      // :: error: [assignment]
      @LTLengthOf("this.arr") int x = j;
    }
  }

  @SuppressWarnings("index") // only the return type matters
  static @LTLengthOf(value = "#1", offset = "#2") int minusOffset(int[] array, int z, int unused) {
    return array.length - z - 1;
  }

  static void laterArgumentIncrementsOffset(int[] a, int z, int i) {
    int j;
    if (minusOffset(a, z, z++) >= (j = i)) {
      // The bound is about the value of `z` before the increment.
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "z") int x = j;
    }
  }

  static void laterArgumentKeepsOffset(int[] a, int z, int i) {
    int j;
    if (minusOffset(a, z, 0) >= (j = i)) {
      @LTLengthOf(value = "a", offset = "z") int x = j;
    }
  }

  void sequenceOfNotEqualUnchanged(int[] a, @LTLengthOf(value = "#1", offset = "-1") int i) {
    if (a.length != i) {
      @LTLengthOf("a") int x = i;
    }
  }

  static void longConstantOffset(int[] a, long x, long y) {
    // -4294967296L is not an int.  Narrowing it to an int would yield 0.
    if ((x = y) + -4294967296L < a.length) {
      // :: error: [assignment]
      @LTLengthOf("a") long w = x;
      // :: error: [assignment]
      @LTLengthOf("a") long v = y;
    }
  }

  // If a.length is 10, limit is 12, and y is 15, then the condition is true, but x is not less than
  // a.length.  The offset of the bound for x is -2 - 2147483647, which is not an int.
  static void composedOffsetOverflow(
      int[] a, @LTLengthOf(value = "#1", offset = "-3") long limit, long y) {
    long x;
    if ((x = y) - 2147483647 < limit) {
      // :: error: [assignment]
      @LTLengthOf("a") long bad = x;
    }
  }

  // The composed offset -2 - 100 is an int, so the bound for x is kept.
  static void composedOffsetInRange(
      int[] a, @LTLengthOf(value = "#1", offset = "-3") long limit, long y) {
    long x;
    if ((x = y) - 100 < limit) {
      @LTLengthOf(value = "a", offset = "-102") long good = x;
    }
  }

  // The dimension is evaluated before `a` is reassigned, so the `a.length` in it is the length of
  // the old array.  If `a.length` is 10 and `y` is 5 before the statement, then `x` is 5 and
  // `a.length` is 15 afterward.
  static void arrayDimensionWithReassignedLength(int[] a, int x, @NonNegative int y) {
    a = new int[(x = y) + a.length];
    // :: error: [assignment]
    @LTEqLengthOf("a") int bad = x + a.length;
  }

  @IntVal(1) int shrinkArr() {
    arr = new int[0];
    return 1;
  }

  // `shrinkArr()` reassigns `arr` after `arr.length` is read, so the comparison says nothing about
  // the length of the new `arr`.
  void subtrahendReassignsLengthReceiver(@LTLengthOf("arr") int j) {
    int i;
    if ((i = j) != arr.length - shrinkArr()) {
      // :: error: [assignment]
      @LTLengthOf(value = "arr", offset = "1") int x = i;
    }
  }

  void otherOperandReassignsLengthReceiver(int[] b, int[] c, int[] d) {
    if ((this.arr = b).length == setArr(c, d).length) {
      // `setArr` sets `this.arr` to `c`, which might not have the same length as `b` and `d`.
      // :: error: [assignment]
      int @SameLen("b") [] x = this.arr;
    }
  }

  void otherOperandReassignsArrayOfGreater(int i, int[] c) {
    if (lessThanArrLength > (i = (arr = c).length)) {
      // `lessThanArrLength` is less than the length of the array that `arr` referred to before the
      // right operand reassigned `arr`.  `i` is the length of the new array.
      // :: error: [assignment]
      @LTLengthOf("arr") int y = i;
    }
  }

  void otherOperandReassignsArrayOfGreaterOrEqual(int i, int[] c) {
    if (lessThanArrLength >= (i = (arr = c).length)) {
      // :: error: [assignment]
      @LTLengthOf("arr") int y = i;
    }
  }

  // The right operand reassigns `b`, which the type of the left operand `a` names.
  static void otherOperandReassignsSameLenOfLeft(int[] a, int[] c, int[] d) {
    int[] b = a;
    if (a.length == (c = (b = new int[0]) == null ? d : d).length) {
      // `b` is the new array, not the one that has the length of `a`.
      // :: error: [assignment]
      int @SameLen("a") [] x = b;
      int @SameLen("a") [] y = c;
    }
  }

  // The right operand reassigns `b`, but `e` still has the length of `a`.
  static void otherOperandReassignsSameLenOfLeftKeepsOthers(int[] a, int[] c, int[] d) {
    int[] b = a;
    int[] e = a;
    if (a.length == (c = (b = new int[0]) == null ? d : d).length) {
      int @SameLen("e") [] y = c;
    }
  }

  void otherOperandCallReassignsArray(@LTLengthOf("arr") int x, @NonNegative int i, int[] c) {
    if (x > i + resetArr(c)) {
      // `resetArr` reassigns `arr`, so `i` might not be less than the length of the new array.
      // :: error: [assignment]
      @LTLengthOf("arr") int y = i;
    }
  }

  void equalityReassignsArray(int j, int[] c) {
    if (lessThanArrLength == (j = (arr = c).length)) {
      // `lessThanArrLength` is less than the length of the array that `arr` referred to before the
      // right operand reassigned `arr`.
      // :: error: [assignment]
      @LTLengthOf("arr") int y = j;
    }
  }

  // The offset is the constant 1, even though the subtrahend is an assignment.
  static void constantOffsetAssignment(int[] a, int j, int k) {
    if (j - (k = 1) < a.length) {
      @LTEqLengthOf("a") int x = j;
    }
  }

  static int[] second(Object x, int[] y) {
    return y;
  }

  static void lengthComparisonReassignsInheritedName(int[] a, int[] replacement, int[] d, int[] c) {
    int[] b = a;
    if (b.length == (c = second(a = replacement, d)).length) {
      int @SameLen("b") [] x = c;
      // `b` has the length of the array that `a` referred to before the comparison reassigned `a`.
      // :: error: [assignment]
      int @SameLen("a") [] y = c;
    }
  }

  static void lengthComparisonKeepsInheritedName(int[] a, int[] d, int[] c) {
    int[] b = a;
    if (b.length == (c = second(b, d)).length) {
      int @SameLen("b") [] x = c;
      int @SameLen("a") [] y = c;
    }
  }

  static void smallerOperandMentionsReassignedArray(int[] a, int[] b, int[] c, int i) {
    if ((i = (a = b).length - 1) < (a = c).length + 100) {
      // The type `@LTLengthOf("a")` of the left operand is about `b`, not `c`.
      // :: error: [assignment]
      @LTLengthOf("a") int y = i;
    }
  }

  static void wideningOfAssignment(@NonNegative int i, @NonNegative int j) {
    if ((i = j) > 0L) {
      @Positive int x = i;
      @Positive int y = j;
    }
  }

  static void neqLengthOfReassignedArray(int[] a, int[] b, int i) {
    if (a.length != (i = (a = b).length)) {
      // The comparison is about the length of the original `a`, not of `b`.
      // :: error: [assignment]
      @LTLengthOf("a") int y = i;
    }
  }

  static void sink(int[] a, int x, int y) {}

  // The dimension relates `i` to the length of `a` when the assignment to `a` completes.  The
  // reassignment of `i` in a later argument does not matter, because the store accounts for it.
  static void arrayDimensionOperandReassignedLater(@NonNegative int i) {
    int[] a;
    sink(a = new int[i + 1], a[i], i = 0);
  }

  static class Holder {
    int[][] a = new int[0][0];
    @NonNegative int zero = 0;
  }

  // The assignment stores the new array into the old `h.a`, but the second dimension reassigns
  // `h`, so afterward `h.a` is `other.a`, which might be shorter.
  static int arrayDimensionTargetReceiverReassigned(
      Holder h, Holder other, @NonNegative int i, int j) {
    h.a = new int[(j = i) + 1][(h = other).zero];
    // :: error: [array.access.unsafe.high]
    int[] x = h.a[j];
    // :: error: [array.access.unsafe.high]
    int[] y = h.a[i];
    return 0;
  }

  // Nothing in the right-hand side reassigns `h`.
  static int arrayDimensionTargetReceiverNotReassigned(Holder h, @NonNegative int i, int j) {
    h.a = new int[(j = i) + 1][h.zero];
    int[] x = h.a[j];
    int[] y = h.a[i];
    return 0;
  }

  @IntVal(1) int incrementF() {
    f++;
    return 1;
  }

  // `incrementF()` changes `this.f` after it is read for the dimension, so after the assignment
  // `this.f` might be `a.length`.
  void arrayDimensionOperandChangedInDimension() {
    int[] a = new int[this.f + incrementF()];
    // :: error: [array.access.unsafe.high]
    int x = a[this.f];
  }

  // `incrementF()`, in the second dimension, changes `this.f` after it is read for the first
  // dimension.  If `this.f` is 0 before the statement, then afterward `this.f` is 1 and `a.length`
  // is 0.
  void arrayDimensionChangedByLaterDimension() {
    int[][] a = new int[this.f][incrementF()];
    // :: error: [assignment]
    @LTEqLengthOf("a") int x = this.f;
  }

  // The fact about `i` names the old value of `z`, which the right operand reassigns.  The
  // comparison must not restore that fact for the new value of `z`.
  void smallerFactNamesVariableAssignedInLarger(int[] a, int i, int z, int r) {
    if (i + z < a.length) {
      @LTLengthOf(value = "a", offset = "z") int before = i;
      if (i < (z = r)) {
        // :: error: [assignment]
        @LTLengthOf(value = "a", offset = "z") int after = i;
      }
    }
  }

  // As above, for a non-strict comparison.
  void rightFactNamesVariableAssignedInLeft(int[] a, int i, int z, int r) {
    if (i + z < a.length) {
      @LTLengthOf(value = "a", offset = "z") int before = i;
      if (i <= (z = r)) {
        // :: error: [assignment]
        @LTLengthOf(value = "a", offset = "z") int after = i;
      }
    }
  }

  // The subtrahend reassigns the minuend `i`, so the bound of the new value of `i` says nothing
  // about the subtrahend.  If `a.length` is 10, `i` is initially 20, and `y` is 15, then the
  // comparison is true, but `x` is 15.
  void subtrahendReassignsMinuend(int[] a, @LTEqLengthOf("#1") int limit, int y) {
    int i = 20;
    int x;
    if (i - (x = (i = limit) + y) > 0) {
      // :: error: [assignment]
      @LTLengthOf("a") int z = x;
    }
  }
}
