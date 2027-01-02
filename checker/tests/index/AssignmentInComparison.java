import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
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
