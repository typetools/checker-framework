import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.PolyUpperBound;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.dataflow.qual.SideEffectFree;

// A bound in the type of an operand of a comparison refers to a sequence as it was when the operand
// was evaluated.  If the other operand reassigns the sequence, the bound must not be used to refine
// the types of expressions after the comparison.

public class UpperBoundComparisonChangesSequence {

  int[] a = new int[2];

  // Not side-effect-free.
  int replaceAndReturnTwo() {
    a = new int[0];
    return 2;
  }

  // Not side-effect-free.
  @NonNegative @LTEqLengthOf("this.a") int shrink() {
    a = new int[1];
    return 1;
  }

  // If this.a has length 2 before the call, then i is 2 but this.a has length 0 after the call.
  void eqChanged() {
    int i;
    if (this.a.length == (i = replaceAndReturnTwo())) {
      // :: error: (assignment)
      @LTEqLengthOf("this.a") int j = i;
    }
  }

  void eqUnchanged(int k) {
    int i;
    if (this.a.length == (i = k)) {
      @LTEqLengthOf("this.a") int j = i;
    }
  }

  // If this.a has length 2 before the call, then the comparison is 2 != 1, but i is 1 and this.a
  // has length 1 after the call.
  void neqChanged() {
    int i;
    if (this.a.length != (i = shrink())) {
      // :: error: (array.access.unsafe.high)
      int x = this.a[i];
    }
  }

  void neqUnchanged(@NonNegative @LTEqLengthOf("this.a") int k) {
    int i;
    if (this.a.length != (i = k)) {
      int x = this.a[i];
    }
  }

  // The left operand is an assignment whose value, `this.a.length`, does not change.
  void gtAssignmentOperand(@NonNegative int k) {
    int limit;
    if ((limit = this.a.length) > k) {
      int x = this.a[k];
    }
  }

  void gteAssignmentOperand(@NonNegative int k) {
    int limit;
    if ((limit = this.a.length) >= k) {
      @LTEqLengthOf("this.a") int j = k;
    }
  }

  // The right operand reassigns `this.a`, so the bound from the left operand does not hold.
  void gtAssignmentOperandChanged(@NonNegative int k) {
    int limit;
    if ((limit = this.a.length) > k + replaceAndReturnTwo()) {
      // :: error: (array.access.unsafe.high)
      int x = this.a[k];
    }
  }

  int[] b = new int[3];

  // Not side-effect-free.
  int replaceBAndReturnTwo() {
    b = new int[0];
    return 2;
  }

  // If this.b has length 3 and k is 0, then the comparison is 3 > 0 + 2, but this.b has length 0
  // after the call.
  void gtAssignmentOperandChangedNoOverflow(@NonNegative int k) {
    int limit;
    if ((limit = this.b.length) > k + replaceBAndReturnTwo()) {
      // :: error: (array.access.unsafe.high)
      int x = this.b[k];
    }
  }

  final int[] c = new int[3];

  // Not side-effect-free.
  @IntVal(1) int shrinkToOne() {
    a = new int[1];
    return 1;
  }

  // shrinkToOne() reassigns this.a, so the bound for this.a does not hold after the comparison, but
  // the bound for the final field this.c does.  The range of k ensures that k + 1 does not
  // overflow.
  void gtKeepsUnchangedBound(
      @LTEqLengthOf({"this.a", "this.c"}) int limit, @IntRange(from = 0, to = 10) int k) {
    if (limit > k + shrinkToOne()) {
      int x = this.c[k];
      // :: error: (array.access.unsafe.high)
      int y = this.a[k];
    }
  }

  // If a has length 10 and b has length 1, then the comparison is 10 > 1, but x is 1 and a has
  // length 1 after the comparison.
  void gtChanged(int[] a, int[] b) {
    int x;
    if (a.length > (x = (a = b).length)) {
      // :: error: (array.access.unsafe.high.range)
      int y = a[x];
    }
  }

  void gtUnchanged(int[] a, int[] b) {
    int x;
    if (a.length > (x = b.length)) {
      int y = a[x];
    }
  }

  // If a has length 10 and b has length 1, then the comparison is 10 >= 1, but x is 1 and a has
  // length 1 after the comparison.
  void gteChanged(int[] a, int[] b) {
    int x;
    if (a.length >= (x = (a = b).length + 1)) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int y = x;
    }
  }

  void gteUnchanged(int[] a, int[] b) {
    int x;
    if (a.length >= (x = b.length + 1)) {
      @LTEqLengthOf("a") int y = x;
    }
  }

  // Not side-effect-free.  Returns 0, so `this.a.length - reset()` has a known offset.
  @IntVal(0) int reset() {
    a = new int[1];
    return 0;
  }

  // If this.a has length 2 before the call, then the comparison is 2 != 1, but i is 1 and this.a
  // has length 1 after the call.
  void neqChangedByOffset() {
    int i;
    if (this.a.length - reset() != (i = this.a.length)) {
      // :: error: (array.access.unsafe.high)
      int x = this.a[i];
    }
  }

  // The case of the switch expression calls `reset()` after it reads `this.a.length`.  If this.a
  // has length 2 and i is 1 before the comparison, then the comparison is 2 > 1, but this.a has
  // length 1 after it.
  void switchCaseChanged(int k, @NonNegative int i) {
    int j;
    if ((switch (k) {
          default -> this.a.length - reset();
        })
        > (j = i)) {
      // :: error: (array.access.unsafe.high.range)
      int x = this.a[j];
    }
  }

  // The case of the switch expression calls only a side-effect-free method, which writes nothing.
  void switchCaseSideEffectFreeCall(int k, @NonNegative int i, String s) {
    int j;
    if ((switch (k) {
          default -> s.length();
        })
        > (j = i)) {
      char c = s.charAt(j);
    }
  }

  class Resetter implements AutoCloseable {
    // Not side-effect-free.
    @Override
    public void close() {
      a = new int[0];
    }
  }

  // Leaving the try-with-resources statement calls `close()`, which replaces `this.a`, after the
  // case reads `this.a.length`.  If this.a has length 2 and i is 1 before the comparison, then the
  // comparison is 2 > 1, but this.a is empty after it.
  void switchCaseImplicitClose(int k, @NonNegative int i, Resetter resource) {
    int j;
    if ((switch (k) {
          default -> {
            try (Resetter r = resource) {
              yield this.a.length;
            }
          }
        })
        > (j = i)) {
      // :: error: (array.access.unsafe.high.range)
      int x = this.a[j];
    }
  }

  @NonNegative int keepSecond(Object o, @NonNegative int x) {
    return x;
  }

  // If i is 0 and this.a has length 1 before the comparison, the comparison is 0 == 0, but this.a
  // is empty after it.
  void postfixChanged(@NonNegative @LTLengthOf("this.a") int index) {
    // `i` has no declared type, so `i++` is legal although `index + 1` might be `this.a.length`.
    int i = index;
    int j;
    if (i++ == (j = keepSecond(this.a = new int[0], 0))) {
      // :: error: (array.access.unsafe.high)
      int x = this.a[j];
    }
  }

  @SideEffectFree
  static @PolyUpperBound int id(@PolyUpperBound int x, Object ignored) {
    return x;
  }

  // Not side-effect-free.
  Object resetAndReturnObject() {
    a = new int[0];
    return "";
  }

  // The type of the call is the type of `this.a.length`, which the second argument makes stale.
  // If this.a has length 2 and i is 0, then the comparison is true, but this.a is empty after it.
  void polyCallArgumentChanged(@NonNegative int i) {
    int j;
    if (id(this.a.length, resetAndReturnObject()) > (j = i)) {
      // :: error: (array.access.unsafe.high.range)
      int x = this.a[j];
    }
  }

  void polyCallArgumentUnchanged(@NonNegative int i) {
    int j;
    if (id(this.a.length, "") > (j = i)) {
      int x = this.a[j];
    }
  }

  void postfixUnchanged(@NonNegative @LTLengthOf("this.a") int index, @NonNegative int k) {
    int i = index;
    int j;
    if (i++ == (j = k)) {
      int x = this.a[j];
    }
  }

  // The declared bound of `shrink()` is about `this.a` after the call, and nothing later changes
  // `this.a`.
  void explicitThisReceiver(@NonNegative int i) {
    int j;
    if (this.shrink() > (j = i)) {
      int x = this.a[j];
    }
  }

  // Not side-effect-free.
  static @PolyUpperBound Integer idBoxed(@PolyUpperBound Integer x, Object ignored) {
    return x;
  }

  // Like `polyCallArgumentChanged`, but the comparison unboxes the result of the call.
  void boxedPolyCallArgumentChanged(
      @NonNegative int i, @NonNegative @LTEqLengthOf("this.a") Integer n) {
    int j;
    if (idBoxed(n, this.a = new int[0]) > (j = i)) {
      // :: error: (assignment)
      @LTLengthOf("this.a") int x = j;
    }
  }

  // The second argument of `Math.min` reassigns `this.a`, so the bound from the first argument does
  // not hold after the comparison.
  void mathMinArgumentChanged(@NonNegative int i) {
    int j;
    if (Math.min(this.a.length, replaceAndReturnTwo()) > (j = i)) {
      // :: error: (array.access.unsafe.high.range)
      int x = this.a[j];
      // :: error: (array.access.unsafe.high.range)
      int y = this.a[i];
    }
  }

  void mathMinArgumentUnchanged(@NonNegative int i, int k) {
    int j;
    if (Math.min(this.a.length, k) > (j = i)) {
      int x = this.a[j];
      int y = this.a[i];
    }
  }

  // The first argument reassigns `this.a` before the evaluation of the second argument, whose bound
  // is about the new array.
  void mathMinSecondArgumentBound(@NonNegative int i) {
    if (Math.min(replaceAndReturnTwo(), this.a.length) > i) {
      int x = this.a[i];
    }
  }
}
