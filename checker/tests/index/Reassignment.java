// Test case for https://github.com/typetools/checker-framework/issues/8621 .
// Reassigning a variable must not leave a type that names it unchanged.  After the reassignment,
// such a type would describe the new value of the variable, not the value for which the type was
// established.  A refined type that names the reassigned variable is discarded.

import java.io.File;
import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LengthOf;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.MinLen;
import org.checkerframework.dataflow.qual.Pure;

public class Reassignment {

  int[] f;

  static int[] sf;

  // The refined type of `i` names `arr`.
  void test(int[] arr, int i) {
    if (i > 0 && i < arr.length) {
      arr = new int[0];
      // :: error: [array.access.unsafe.high.range]
      int j = arr[i];
    }
  }

  // The refined type of `i` names `a`.
  void refinedLocal(int[] a, int[] c) {
    int i = a.length - 1;
    if (i < 0) {
      return;
    }
    a = c;
    // :: error: [array.access.unsafe.high.range]
    a[i] = 0;
  }

  // The refined type of `i` names the field `f`, which is reassigned.
  void refinedFieldFact(int i, int[] c) {
    if (i >= 0 && i < f.length) {
      f = c;
      // :: error: [array.access.unsafe.high.range]
      f[i] = 0;
    }
  }

  // After `m = x`, the `@SameLen("m[0]")` type of `x` is about the old `m[0]`, not the new one.
  void sameLenNamesElementOfReassigned(int @MinLen(1) [][] m, int @MinLen(1) [][] x) {
    if (x.length == m[0].length) {
      m = x;
      // :: error: [assignment]
      int @SameLen("x") [] r = m[0];
    }
  }

  // After `cube[0] = x`, the `@SameLen("cube[0][0]")` type of `x` is about the old `cube[0][0]`.
  void sameLenNamesElementOfReassignedElement(
      int @MinLen(1) [] @MinLen(1) [][] cube, int @MinLen(1) [][] x) {
    if (x.length == cube[0][0].length) {
      cube[0] = x;
      // :: error: [assignment]
      int @SameLen("x") [] r = cube[0][0];
    }
  }

  // The same, where the right-hand side is a new array.
  void sameLenNamesElementOfNewArrayElement(
      int @MinLen(1) [] @MinLen(1) [][] cube, int @MinLen(1) [][] x) {
    if (x.length == cube[0][0].length) {
      cube[0] = new int[x.length][];
      // :: error: [assignment]
      int @SameLen("x") [] r = cube[0][0];
    }
  }

  // The index of the right-hand side reads `rows[0]`, which the assignment assigns, so afterward
  // `rows[rows[0][0]]` might denote a different element than the one that was read.
  void assignmentChangesIndexOfRightHandSide(
      @IntRange(from = 0, to = 1) int @MinLen(2) [] @MinLen(1) [] rows) {
    rows[0] = rows[rows[0][0]];
    // :: error: [assignment]
    int @SameLen("rows[0]") [] r = rows[rows[0][0]];
  }

  // The same, where the expression is in the type of the right-hand side.
  void assignmentChangesIndexInTypeOfRightHandSide(
      @IntRange(from = 0, to = 1) int @MinLen(2) [] @MinLen(1) [] rows,
      @IntRange(from = 0, to = 1) int @MinLen(1) [] c) {
    if (c.length == rows[rows[0][0]].length) {
      rows[0] = c;
      // :: error: [assignment]
      int @SameLen("c") [] r = rows[rows[0][0]];
    }
  }

  // The same, where an operand of an equality test reassigns `m`.
  void sameLenEqualityNamesElementOfReassigned(int @MinLen(1) [][] m, int @MinLen(1) [][] x) {
    if (x.length == m[0].length) {
      if ((m = x) == x) {
        // :: error: [assignment]
        int @SameLen("x") [] r = m[0];
      }
    }
  }

  // A nested assignment in the right operand of an equality test reassigns `m`, whose old value the
  // left operand reads.
  void sameLenEqualityNestedReassignment(int[] m, int[] b, int @MinLen(1) [] c) {
    if (m.length == (b = new int[(m = c).length - 1]).length) {
      // :: error: [assignment]
      int @SameLen("b") [] r = m;
    }
  }

  // A postfix increment in an operand of an equality test reassigns `k`, which the type of the
  // other operand names.
  void sameLenEqualityPostfixIncrement(int[] a, int[][] rows, int k) {
    if (k >= 0 && k + 1 < rows.length && a.length == rows[k].length) {
      if (a.length == rows[k++].length) {
        // :: error: [assignment]
        int @SameLen("rows[k]") [] r = a;
      }
    }
  }

  // The equality must not give `i` the refined type of `i`, which names the old `n`.
  void equalityWithReassignedOffset(int[] a, int i, int n, int m) {
    if (i >= 0 && n >= 0 && i < a.length - n) {
      if (i == (n = m)) {
        // :: error: [assignment]
        @LTLengthOf(value = "a", offset = "n") int z = i;
      }
    }
  }

  // The comparison must not give `i` the refined type of `i`, which names the old `n`.
  void comparisonWithReassignedOffset(int[] a, int i, int n, int m) {
    if (i >= 0 && n >= 0 && i < a.length - n) {
      if (i <= (n = m)) {
        // :: error: [assignment]
        @LTLengthOf(value = "a", offset = "n") int z = i;
      }
    }
  }

  // Test case for https://github.com/typetools/checker-framework/issues/8690 .
  // The refined type of `i` names the array element `arrs[0]`, which is reassigned.
  void refinedArrayElement(int @MinLen(1) [][] arrs, int i, int[] c) {
    if (i >= 0 && i < arrs[0].length) {
      arrs[0] = c;
      // :: error: [array.access.unsafe.high.range]
      arrs[0][i] = 0;
    }
  }

  // A method of a local class might run after an array element is assigned, so the captured value
  // of `j` must not keep its refined type, which names the array element `rows[0]`.
  void capturedValueNamesArrayElement(int @MinLen(1) [][] rows, int i, int[] c) {
    if (i >= 0 && i < rows[0].length) {
      int j = i;
      rows[0] = c;
      class Local {
        void use() {
          // :: error: [array.access.unsafe.high.range]
          rows[0][j] = 0;
        }
      }
    }
  }

  int @MinLen(1) [][] arrsField = new int[1][];

  @org.checkerframework.dataflow.qual.Pure
  int[] getFirstArr() {
    return arrsField[0];
  }

  // The refined type of `i` names a method call that reads the array element `arrsField[0]`, which
  // is reassigned.  The access should issue an error, but the checker does not discard a refined
  // type that contains a method call when an array element is assigned.  This omission is unsound;
  // see the "Reassigning a variable that a type names" section of the manual.
  void refinedMethodCallReadingArrayElement(int i, int[] c) {
    if (i >= 0 && i < this.getFirstArr().length) {
      arrsField[0] = c;
      this.getFirstArr()[i] = 0;
    }
  }

  // `other` might be an alias of `arrs`, so `other[0] = c` might reassign `arrs[0]`.
  void refinedArrayElementOfAlias(
      int @MinLen(1) [][] arrs, int @MinLen(1) [][] other, int i, int[] c) {
    if (i >= 0 && i < arrs[0].length) {
      other[0] = c;
      // :: error: [array.access.unsafe.high.range]
      arrs[0][i] = 0;
    }
  }

  // `objects` might be an alias of `arrs`, because arrays are covariant, so `objects[0] = c` might
  // reassign `arrs[0]`.
  void refinedArrayElementOfCovariantAlias(
      int @MinLen(1) [][] arrs, Object @MinLen(1) [] objects, int i, int[] c) {
    if (i >= 0 && i < arrs[0].length) {
      objects[0] = c;
      // :: error: [array.access.unsafe.high.range]
      arrs[0][i] = 0;
    }
  }

  // Assigning `cube[0]` reassigns a part of `cube[0][0]`.
  void refinedNestedArrayElement(
      int @MinLen(1) [] @MinLen(1) [][] cube, int i, int @MinLen(1) [][] c) {
    if (i >= 0 && i < cube[0][0].length) {
      cube[0] = c;
      // :: error: [array.access.unsafe.high.range]
      cube[0][0][i] = 0;
    }
  }

  // Where `alias[0]` is assigned, `rows` denotes a different local variable, whose elements are not
  // arrays.  The refined type of `j` names the `rows` that is an alias of `alias`.
  void capturedValueNamesElementOfShadowedLocal(int @MinLen(1) [][] alias, int i) {
    Runnable r = () -> {};
    if (i >= 0) {
      int @MinLen(1) [][] rows = alias;
      if (i < rows[0].length) {
        final int j = i;
        r =
            () -> {
              // :: error: [array.access.unsafe.high.range]
              rows[0][j] = 0;
            };
      }
    }
    if (i >= 0) {
      boolean[] rows = {true};
      alias[0] = new int[0];
    }
    r.run();
  }

  boolean[] flags = {true};

  // Where `alias[0]` is assigned, `flags` denotes the field, whose elements are not arrays.  The
  // refined type of `j` names the local variable `flags`, which is an alias of `alias`.
  void capturedValueNamesElementOfLocalThatHidesField(int @MinLen(1) [][] alias, int i) {
    Runnable r = () -> {};
    if (i >= 0) {
      int @MinLen(1) [][] flags = alias;
      if (i < flags[0].length) {
        final int j = i;
        r =
            () -> {
              // :: error: [array.access.unsafe.high.range]
              flags[0][j] = 0;
            };
      }
    }
    alias[0] = new int[0];
    r.run();
  }

  // Within `Local`, "this.arrsField" would denote a field whose elements are not arrays.  The
  // refined type of `j` names the field `arrsField` of the enclosing class, which might be an alias
  // of `alias`.
  void capturedValueNamesElementOfHiddenField(int @MinLen(1) [][] alias, @NonNegative int i) {
    if (i < arrsField[0].length) {
      final int j = i;
      class Local {
        boolean[] arrsField = {true};

        void use() {
          alias[0] = new int[0];
          // :: error: [array.access.unsafe.high.range]
          Reassignment.this.arrsField[0][j] = 0;
        }
      }
    }
  }

  // Reassigning an array to a new array whose length is `i` does not restore the fact that `i` is
  // less than the length of the old array.
  void newArrayDimension(int[] a, int i) {
    if (i >= 0 && i < a.length) {
      a = new int[i];
      // :: error: [array.access.unsafe.high]
      a[i] = 0;
    }
  }

  // The same, where the dimension is an expression.
  void newArrayDimensionExpression(int[] a, int i) {
    if (i >= 0 && i + 1 < a.length) {
      a = new int[i + 1];
      a[i] = 0;
      // :: error: [array.access.unsafe.high]
      a[i + 1] = 0;
    }
  }

  // The dimension names the reassigned array.  Its `a.length` is the length of the old array, so
  // no bound in terms of `a.length` is established for the new array.
  void newArrayDimensionNamesArray(int[] a, int i) {
    if (i >= 0) {
      a = new int[i + a.length];
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "a.length - 1") int k = i;
    }
  }

  // The dimension names the reassigned array, and an operand of the dimension is its length.  No
  // bound on the new array's length is established for `a.length`.
  void newArrayDimensionIsLengthPlusOne(int[] a) {
    a = new int[a.length + 1];
    // :: error: [array.access.unsafe.high]
    a[a.length] = 0;
  }

  // A later dimension reassigns the variable that is the first dimension, so afterward the variable
  // is not the length of the new array.
  void laterDimensionReassignsFirstDimension(int[][] a, int n, int m) {
    if (n >= 0 && m >= 0) {
      a = new int[n][n = m];
      // :: error: [assignment]
      @LTEqLengthOf("a") int k = n;
    }
  }

  // A later dimension reassigns the index in the target.  The target was evaluated before the
  // dimensions, so afterward `arrs[k]` names a different array than the one that was assigned.
  void laterDimensionReassignsTargetIndex(int[][][] arrs, int n, int k) {
    if (n >= 0 && k >= 0 && k < arrs.length) {
      arrs[k] = new int[n][k = 1];
      // :: error: [assignment]
      @LTEqLengthOf("arrs[k]") int m = n;
    }
  }

  // A narrowing conversion of a variable to itself changes its value, so it is not a
  // self-assignment.
  void narrowingSelfAssignment(int i, long end) {
    if (i < end) {
      end = (int) end;
      // :: error: [assignment]
      @LessThan("end") int j = i;
    }
  }

  Holder holder = new Holder();

  @org.checkerframework.dataflow.qual.Pure
  Holder getHolder(int k) {
    return holder;
  }

  // A narrowing conversion within the target, which `JavaExpression` does not represent, makes the
  // two sides of the assignment syntactically equal.  But the assignment might assign a different
  // field than it reads, so it is not a self-assignment.
  void narrowingInTargetIsNotSelfAssignment(int i, int x) {
    if (i >= 0 && i < this.getHolder(0).arr.length) {
      this.getHolder((short) x).arr = this.getHolder(x).arr;
      // :: error: [array.access.unsafe.high.range]
      this.getHolder(0).arr[i] = 0;
    }
  }

  @org.checkerframework.dataflow.qual.SideEffectFree
  int first(int x, Object o) {
    return x;
  }

  // An increment in the target of an assignment in an operand of an equality test makes the two
  // sides of the assignment syntactically equal.  But the assignment assigns the field of a
  // different element than the one it reads, so it is not a self-assignment, and the equality must
  // not give `j` the refined type of `i`, which names the field `arr`.
  void incrementInEqualityIsNotSelfAssignment(
      Holder @MinLen(20) [] boxes, @IntRange(from = 0, to = 10) int start, int i, int j) {
    int k = start;
    if (i >= 0 && i < boxes[0].arr.length) {
      if (i == (j = first(i, boxes[k++].arr = boxes[k++].arr))) {
        // :: error: [array.access.unsafe.high.range]
        boxes[0].arr[j] = 0;
      }
    }
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] getF() {
    return this.f;
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] é() {
    return this.f;
  }

  // The refined type of `i` names a method call, whose name is not ASCII, that reads the field `f`,
  // which is reassigned.
  void refinedNonAsciiMethodCallFact(int i) {
    if (i >= 0 && i < this.é().length) {
      this.f = new int[0];
      // :: error: [array.access.unsafe.high.range]
      this.é()[i] = 0;
    }
  }

  // An instance initializer of an anonymous class in an operand of an equality test reassigns the
  // field that the type of the other operand names.
  void anonymousClassInitializerInEquality(int i, int j, int[] c) {
    if (i >= 0 && i < f.length) {
      if (i
          == (j =
              new Object() {
                {
                  f = c;
                }
              }.hashCode())) {
        // :: error: [array.access.unsafe.high.range]
        f[j] = 0;
      }
    }
  }

  // The same, where the anonymous class has a field `f` that hides the field that is reassigned.
  void anonymousClassInitializerWithHidingField(int i, int j, int[] c) {
    if (i >= 0 && i < f.length) {
      if (i
          == (j =
              new Object() {
                int[] f;

                {
                  Reassignment.this.f = c;
                }
              }.hashCode())) {
        // :: error: [array.access.unsafe.high.range]
        f[j] = 0;
      }
    }
  }

  // The refined type of `i` names a method call that reads the field `f`, which is reassigned.
  void refinedMethodCallFact(int i) {
    if (i >= 0 && i < this.getF().length) {
      this.f = new int[0];
      // :: error: [array.access.unsafe.high.range]
      this.getF()[i] = 0;
    }
  }

  // An operand of an equality test reassigns the array that the type of the other operand names.
  void equalityReassignsArray(int[] a, int[] c, int i) {
    if (i >= 0 && i < a.length) {
      if (i == (a = c).length) {
        // :: error: [array.access.unsafe.high.range]
        a[i] = 0;
      }
    }
  }

  int[] choose(int[] x, int[] y) {
    return y;
  }

  // An operand of an equality test reassigns the array that the SameLen type of the other operand
  // names.  The equality must not give `b` the same length as the new `a`.
  void equalityReassignsSameLenArray(int[] a, int[] b, int[] c, int[] d, int i) {
    if (a.length == b.length) {
      if (b == choose(a = c, d)) {
        if (i >= 0 && i < a.length) {
          // :: error: [array.access.unsafe.high]
          b[i] = 0;
        }
      }
    }
  }

  // An operand of an equality test reassigns `k`, which the other operand `rows[k]` names.  The
  // equality compares the row that `rows[k]` denoted before the reassignment, so it must not give
  // `rows[k]`, which afterward denotes a different row, the same length as `b`.  For example, if
  // `saved` is `rows[0]`, `k` is 0, and `rows[1]` is empty, then the equality is true, but
  // afterward `rows[k]` is the empty `rows[1]`.
  void equalityReassignsSelectorOfSequence(
      int @MinLen(2) [][] rows, @IntRange(from = 0, to = 1) int k, int[] b, int[] saved, int i) {
    if (rows[k] == (b = pickSecond(k = 1 - k, saved))) {
      if (i >= 0 && i < b.length) {
        // :: error: [array.access.unsafe.high]
        rows[k][i] = 0;
      }
    }
  }

  static class RowHolder {
    int @MinLen(1) [][] rows = new int[1][];

    @org.checkerframework.dataflow.qual.Pure
    static @IntRange(from = 0, to = 0) int zero() {
      return 0;
    }
  }

  // The left operand reads `holder` before it reassigns `holder`, so afterward
  // `holder.rows[Reassignment.RowHolder.zero()]` might denote a different sequence than the one
  // that was compared.  The equality must not give it the same length as `b`.
  @SuppressWarnings("static") // the static method `zero` is called on an expression
  void equalityOperandReassignsVariableItNames(RowHolder holder, RowHolder other, int[] b) {
    if (holder.rows[(holder = other).zero()].length == b.length) {
      // :: error: [assignment]
      int @SameLen("holder.rows[Reassignment.RowHolder.zero()]") [] out = b;
    }
  }

  // A postfix decrement in an operand of an equality test reassigns the variable that the type of
  // the other operand names.
  void postfixDecrementInEquality(@LessThan("#2") int i, int end) {
    int j;
    if (i == (j = end-- - 1)) {
      // :: error: [assignment]
      @LessThan("end") int k = j;
    }
  }

  // A bare postfix decrement in an operand of an equality test reassigns the variable that the type
  // of the other operand names.
  void barePostfixDecrementInEquality(int j, int end) {
    if (end <= end) {
      if (j == end--) {
        // :: error: [assignment]
        @LessThan("end + 1") int k = j;
      }
    }
  }

  // A static initializer of an anonymous class in an operand of an equality test reassigns the
  // field that the type of the other operand names.
  void anonymousClassStaticInitializerInEquality(int i, int j) {
    if (i >= 0 && i < sf.length) {
      if (i
          == (j =
              new Object() {
                static {
                  sf = new int[0];
                }
              }.hashCode())) {
        // :: error: [array.access.unsafe.high.range]
        sf[j] = 0;
      }
    }
  }

  // A postfix increment in a later dimension reassigns the first dimension.
  void postfixIncrementInLaterDimension(int n) {
    if (n >= 0) {
      int[][] a = new int[n][n++];
      // :: error: [assignment]
      @LTEqLengthOf("a") int k = n;
    }
  }

  // A postfix increment of an `Integer` in a later dimension reassigns the first dimension.  The
  // control flow graph unboxes the value of the increment.
  void postfixIncrementOfIntegerInLaterDimension(Integer n) {
    if (n >= 0) {
      int[][] a = new int[n.intValue()][n++];
      // :: error: [assignment]
      @LTEqLengthOf("a") int k = n.intValue();
    }
  }

  // An operand of the dimension reassigns the other operand, so no bound that is derived from the
  // dimension is stored for the other operand, whose value is now different.
  void dimensionOperandReassignsOtherOperand(int n) {
    if (n >= 0) {
      int[] a = new int[n + (n = 1)];
      // :: error: [array.access.unsafe.high.constant]
      a[n] = 0;
    }
  }

  // A later dimension reassigns an array that the type of the first dimension names.
  void laterDimensionReassignsOtherArray(int[][] a, int[] b, int n) {
    if (n >= 0 && n < b.length) {
      a = new int[n][(b = new int[0]).length];
      // :: error: [assignment]
      @LTLengthOf("b") int k = n;
    }
  }

  static class SharedHolder {
    static SharedHolder shared = new SharedHolder();

    int[] arr = new int[0];
  }

  // `JavaExpression` represents both sides as `SharedHolder.shared.arr`, discarding the qualifying
  // expressions of the static field `shared`.  But the assignment assigns `left.arr` the value of
  // `right.arr`, so it is not a self-assignment.
  void staticFieldQualifierIsNotSelfAssignment(SharedHolder left, SharedHolder right, int i) {
    if (i >= 0 && i < left.arr.length) {
      ((SharedHolder.shared = left).shared).arr = ((SharedHolder.shared = right).shared).arr;
      // :: error: [array.access.unsafe.high.range]
      left.arr[i] = 0;
    }
  }

  // The same, in an operand of an equality test.  The equality must not give `j` the refined type
  // of `i`, which names the field `arr`.
  void staticFieldQualifierInEqualityIsNotSelfAssignment(
      SharedHolder left, SharedHolder right, int i, int j) {
    if (i >= 0 && i < left.arr.length) {
      if (i
          == (j =
              first(
                  i,
                  ((SharedHolder.shared = left).shared).arr =
                      ((SharedHolder.shared = right).shared).arr))) {
        // :: error: [array.access.unsafe.high.range]
        left.arr[j] = 0;
      }
    }
  }

  static class Cursor {
    int[] arr = new int[0];

    // Deterministic, but not side-effect-free:  it might advance a cursor, so consecutive calls
    // might return different objects.
    @org.checkerframework.dataflow.qual.Deterministic
    Cursor take() {
      return this;
    }
  }

  // `take()` is not side-effect-free, so the assignment might assign a different object's field
  // than the one it reads.
  void sideEffectingReceiverIsNotSelfAssignment(Cursor c, int i, int j) {
    if (i >= 0 && i < c.take().arr.length) {
      if (i == (j = first(i, c.take().arr = c.take().arr))) {
        // :: error: [array.access.unsafe.high.range]
        c.take().arr[j] = 0;
      }
    }
  }

  static class Init {
    static SharedHolder trigger = initialize();

    static SharedHolder initialize() {
      SharedHolder.shared = new SharedHolder();
      return SharedHolder.shared;
    }
  }

  // `JavaExpression` represents both sides as `SharedHolder.shared.arr`.  But reading
  // `Init.trigger` might initialize `Init`, which changes `SharedHolder.shared` after the left-hand
  // side has read it, so the assignment is not a self-assignment.
  void staticFieldReadInQualifierIsNotSelfAssignment(int i) {
    if (i >= 0 && i < SharedHolder.shared.arr.length) {
      SharedHolder.shared.arr = Init.trigger.shared.arr;
      // :: error: [array.access.unsafe.high.range]
      SharedHolder.shared.arr[i] = 0;
    }
  }

  // A pure method that might choose a holder based on the identity of its argument.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pick(Object[] key) {
    return SharedHolder.shared;
  }

  // Each `new Object[0]` creates a different array, so the two calls to `pick` might return
  // different holders, and the assignment is not a self-assignment.
  void freshArrayInReceiverIsNotSelfAssignment(int i, int j) {
    if (i >= 0 && i < pick(new Object[0]).arr.length) {
      if (i == (j = first(i, pick(new Object[0]).arr = pick(new Object[0]).arr))) {
        // :: error: [array.access.unsafe.high.range]
        pick(new Object[0]).arr[j] = 0;
      }
    }
  }

  // A pure method that might choose a holder based on the identity of its varargs array.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pickAny(Object... keys) {
    return SharedHolder.shared;
  }

  // Each call to `pickAny()` passes a different, freshly created varargs array, so the two calls
  // might return different holders, and the assignment is not a self-assignment.
  void varargsArrayInReceiverIsNotSelfAssignment(int i, int j) {
    if (i >= 0 && i < pickAny().arr.length) {
      if (i == (j = first(i, pickAny().arr = pickAny().arr))) {
        // :: error: [array.access.unsafe.high.range]
        pickAny().arr[j] = 0;
      }
    }
  }

  static int which = 0;

  static class InitWhich {
    static int trigger = initialize();

    static int initialize() {
      which = 1;
      return 0;
    }
  }

  // A pure method that might choose a holder based on its arguments.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pick(int key, int other) {
    return SharedHolder.shared;
  }

  // Reading `InitWhich.trigger` might initialize `InitWhich`, which changes `which` after the
  // left-hand side has read it, so the two calls to `pick` might return different holders, and the
  // assignment is not a self-assignment.
  void classInitializationInArgumentIsNotSelfAssignment(int i, int j) {
    if (i >= 0 && i < pick(which, InitWhich.trigger).arr.length) {
      if (i
          == (j =
              first(i, pick(which, InitWhich.trigger).arr = pick(which, InitWhich.trigger).arr))) {
        // :: error: [array.access.unsafe.high.range]
        pick(which, InitWhich.trigger).arr[j] = 0;
      }
    }
  }

  // `Reassignment` is initialized wherever its code runs, so reading its static field `which`
  // initializes no class, and the assignment is a self-assignment.
  void currentClassStaticFieldSelfAssignmentKeepsRefinement(int i, int j) {
    if (i >= 0 && i < pick(which, 0).arr.length) {
      if (i == (j = first(i, pick(which, 0).arr = pick(which, 0).arr))) {
        pick(which, 0).arr[j] = 0;
      }
    }
  }

  // The target's index reads `box.n` and then reassigns `box`.  The Java expression for the target
  // omits the qualifier `(box = other)` of the static field `width`, so afterward it denotes an
  // element selected by the new `box.n`, which might differ from the element that was assigned.
  void targetIndexReassignsVariableItNames(
      int @MinLen(21) [][] rows,
      Box box,
      Box other,
      @NonNegative int n,
      @IntRange(from = 0, to = 100) int i) {
    rows[box.n + (box = other).width] = new int[n];
    if (i < n) {
      // :: error: [array.access.unsafe.high.range]
      rows[box.n + Box.width][i] = 0;
    }
  }

  // An operand of an equality test reassigns `k`, the index of its own assignment target, after
  // the target was evaluated.  When `k` is 0 on entry, the assignment writes `rows[0]`, but
  // afterward `rows[k]` denotes `rows[1]`, so the equality must not give `rows[k]` the same length
  // as `saved`.
  void equalityOperandReassignsIndexOfItsTarget(
      int @MinLen(2) [][] rows, @IntRange(from = 0, to = 1) int k, int[] saved, int i) {
    if ((rows[k] = ((k = 1) == 1 ? saved : saved)) == saved) {
      if (i >= 0 && i < saved.length) {
        // :: error: [array.access.unsafe.high]
        rows[k][i] = 0;
      }
    }
  }

  // An operand of an equality test assigns an array element, but reassigns neither the array nor
  // the index, so afterward `rows[0]` denotes the element that was assigned, and the equality gives
  // it the same length as `saved`.
  void equalityOperandAssignsStableArrayElement(int @MinLen(1) [][] rows, int[] saved) {
    if ((rows[0] = new int[1]) == saved) {
      int @SameLen("saved") [] c = rows[0];
    }
  }

  // `Inner` inherits the field `f`, so `this.f` and `Reassignment.this.f` access the same field,
  // but of different objects.
  class Inner extends Reassignment {
    // The assignment assigns the field of the current object the value of the field of the
    // enclosing object, so it is not a self-assignment.
    void enclosingObjectIsNotSelfAssignment(int i) {
      if (i >= 0 && i < this.f.length) {
        this.f = Reassignment.this.f;
        // :: error: [array.access.unsafe.high.range]
        this.f[i] = 0;
      }
    }

    // A self-assignment of a field of the current object does not discard a refined type that
    // names the field.
    void thisFieldSelfAssignmentKeepsRefinement(int i) {
      if (i >= 0 && i < this.f.length) {
        this.f = this.f;
        this.f[i] = 0;
      }
    }

    // The implicit receiver of `f` is the current object, so the assignment assigns the field of
    // the enclosing object the value of the field of the current object.  It is not a
    // self-assignment.
    void implicitReceiverIsNotSelfAssignment(int i) {
      if (i >= 0 && i < Reassignment.this.f.length) {
        Reassignment.this.f = f;
        // :: error: [array.access.unsafe.high.range]
        Reassignment.this.f[i] = 0;
      }
    }

    // As above, but within an operand of an equality test, so the equality must not give `j` the
    // refined type of `i`, which names `Reassignment.this.f`.
    void implicitReceiverInEqualityIsNotSelfAssignment(int i, int j) {
      if (i >= 0 && i < Reassignment.this.f.length) {
        if (i == (j = first(i, Reassignment.this.f = f))) {
          // :: error: [array.access.unsafe.high.range]
          Reassignment.this.f[j] = 0;
        }
      }
    }

    // A dimension reassigns the inherited field `super.f`, but the array creation still assigns
    // `super.f`, which always denotes the same field, so a bound on the new array's length is
    // established.
    void dimensionReassignsSuperFieldTarget(int[] b, int n) {
      if (n >= 0 && n <= 100) {
        super.f = new int[positiveOf(super.f = b) + n];
        @LTLengthOf("super.f") int k = n;
      }
    }

    // The implicit receiver of the inherited field `f` is the current object, so the assignment is
    // a self-assignment.
    void implicitReceiverSelfAssignmentKeepsRefinement(int i) {
      if (i >= 0 && i < this.f.length) {
        this.f = f;
        this.f[i] = 0;
      }
    }

    // `JavaExpression` discards the qualifying expressions `Reassignment.this` and `this.owner` of
    // the static method `at` and the static field `zero`.  The left-hand side reads `k` from the
    // current object and the right-hand side reads it from the enclosing object, so the two sides
    // might denote different holders, and the assignment is not a self-assignment.
    void staticQualifierObjectReferencesAreNotCompared(int i) {
      if (i >= 0 && i < Reassignment.this.at(this.k + Reassignment.zero).arr.length) {
        Reassignment.this.at(this.k + Reassignment.zero).arr =
            Reassignment.at(Reassignment.this.k + this.owner.zero).arr;
        // :: error: [array.access.unsafe.high.range]
        Reassignment.this.at(this.k + Reassignment.zero).arr[i] = 0;
      }
    }
  }

  @org.checkerframework.dataflow.qual.Pure
  static SharedHolder at(int index) {
    return SharedHolder.shared;
  }

  static int zero = 0;

  int k = 0;

  Reassignment owner = this;

  //
  // Reassignments that must be accepted, and similar ones that must not be
  //

  // Assigning an array element does not discard a refined type that names the array.
  void arrayElementAssignmentKeepsRefinement(int[] a, int i) {
    if (i >= 0 && i < a.length) {
      a[i] = 1;
      a[i] = 2;
    }
  }

  // Assigning an `int` element does not change `grid[i]`, whose type is `int[]`, so the refined
  // type of `j` is kept.
  void primitiveElementAssignmentKeepsRefinement(int[][] grid, @IndexFor("#1") int i, int s) {
    for (int j = 0; j < grid[i].length; j++) {
      grid[i][j] = 0;
      grid[i][j] += s;
      grid[i][j]++;
      grid[i][j] *= 2;
    }
  }

  // The same, where the array and the indices are local variables that are declared in the body,
  // and two loops declare variables with the same names.
  void primitiveElementAssignmentKeepsRefinementOfLocal(int n) {
    int[][] grid = new int[3][3];
    for (int i = 0; i < grid.length; i++) {
      for (int j = 0; j < grid[i].length; j++) {
        grid[i][j] = 0;
        grid[i][j] += n;
      }
    }
    int[][] other = new int[4][4];
    for (int i = 0; i < other.length; i++) {
      for (int j = 0; j < other[i].length; j++) {
        other[i][j] = 0;
        other[i][j] += n;
      }
    }
  }

  // The same, where the index is a lambda parameter.
  java.util.function.IntConsumer primitiveElementAssignmentInLambda(int[][] grid) {
    return i -> {
      if (i >= 0 && i < grid.length) {
        for (int j = 0; j < grid[i].length; j++) {
          grid[i][j] = 0;
          grid[i][j] = 1;
        }
      }
    };
  }

  // The same, where the type of the local variable `classes` contains a wildcard.
  void wildcardElementAssignmentKeepsRefinement(int[] counts) {
    Class<?>[][] classes = new Class<?>[3][3];
    for (int j = 0; j < classes[0].length; j++) {
      classes[0][j] = String.class;
      if (counts.length > 0) {
        counts[0] = 1;
      }
      classes[0][j] = Integer.class;
    }
  }

  // The same, where the refined type names a field of an inner class.  No enclosing class has a
  // field named `innerGrid`, so "this.innerGrid" is unambiguous.
  class InnerWithGrid {
    int[][] innerGrid = new int[3][3];

    void primitiveElementAssignmentKeepsRefinement(@IndexFor("this.innerGrid") int i) {
      for (int j = 0; j < innerGrid[i].length; j++) {
        innerGrid[i][j] = 0;
        innerGrid[i][j] = 1;
      }
    }
  }

  // The same, where the assigned element is of an unrelated array.
  void unrelatedElementAssignmentKeepsRefinement(
      boolean @MinLen(1) [] seen, int @MinLen(1) [][] rows, @NonNegative int j) {
    if (j < rows[0].length) {
      seen[0] = true;
      rows[0][j] = 0;
    }
  }

  // The same, where the refined type names an element of a field.
  void primitiveElementAssignmentKeepsRefinementOfField(@NonNegative int j) {
    if (j < arrsField[0].length) {
      arrsField[0][j] = 0;
      arrsField[0][j] = 1;
    }
  }

  // No code assigns an array element that is an array, so within the lambda and the local class,
  // the captured variable keeps its refined type.
  void captureWithoutArrayElementAssignment(int @MinLen(1) [][] rows, @NonNegative int i) {
    if (i < rows[0].length) {
      final int j = i;
      Runnable r =
          () -> {
            rows[0][j] = 0;
          };
      class Local {
        void use() {
          rows[0][j] = 0;
        }
      }
    }
  }

  // A self-assignment of an array element in an operand of an equality test does not change the
  // element, so the equality gives `j` the refined type of `i`, which names `rows[0]`.
  void arrayElementSelfAssignmentInEqualityKeepsRefinement(int @MinLen(1) [][] rows, int i, int j) {
    if (i >= 0 && i < rows[0].length) {
      if (i == (j = first(i, rows[0] = rows[0]))) {
        rows[0][j] = 0;
      }
    }
  }

  // Assigning an element that holds an array does not change an `int` element, so the dimension
  // `sizes[0]` is less than or equal to the length of the new array.
  void dimensionIsPrimitiveArrayElement(int @MinLen(1) [][] out, int @MinLen(1) [] sizes) {
    if (sizes[0] >= 0) {
      out[0] = new int[sizes[0]];
      @LTEqLengthOf("out[0]") int k = sizes[0];
    }
  }

  // The same, where the `int` element is an operand of the dimension.
  void dimensionOperandIsPrimitiveArrayElement(int @MinLen(1) [][] out, int @MinLen(1) [] sizes) {
    if (sizes[0] >= 0) {
      out[0] = new int[sizes[0] + 1];
      @LTLengthOf("out[0]") int k = sizes[0];
    }
  }

  interface Sizes {
    @org.checkerframework.dataflow.qual.Pure
    @org.checkerframework.checker.index.qual.NonNegative int @MinLen(1) [] sizes();
  }

  // A method call might read the element that the assignment assigns, so no bound is stored for an
  // operand of the dimension that contains a method call.
  void dimensionOperandContainsMethodCall(int @MinLen(1) [][] out, Sizes s) {
    out[0] = new int[s.sizes()[0] + 1];
    // :: error: [assignment]
    @LTLengthOf("out[0]") int k = s.sizes()[0];
  }

  // The index of the target reads `rows[0]`, which the assignment might assign:  if `rows[0]` is
  // empty, then the assignment assigns `rows[0]`, and afterward `rows[rows[0].length]` denotes a
  // different element.  So no bound on the length of the new array is established.
  void targetIndexReadsAssignedElement(int @MinLen(1) [][] rows, int n) {
    if (n >= 0 && rows[0].length < rows.length) {
      rows[rows[0].length] = new int[n + 1];
      // :: error: [assignment]
      @LTLengthOf("rows[rows[0].length]") int k = n;
    }
  }

  @org.checkerframework.dataflow.qual.Pure
  @NonNegative int index() {
    return 0;
  }

  // The index of the target calls `index()`, which might read the element that the assignment
  // assigns, so no bound on the length of the new array is established.
  void targetIndexCallsMethod(int @MinLen(1) [][] rows, int n) {
    if (n >= 0 && index() < rows.length) {
      rows[index()] = new int[n + 1];
      // :: error: [assignment]
      @LTLengthOf("rows[index()]") int k = n;
    }
  }

  // Assigning an element that holds an array does not change the `int` element `sizes[0]`, so the
  // bound on `n` whose offset is `sizes[0] - 1` is established.
  void dimensionOffsetIsPrimitiveArrayElement(
      int @MinLen(1) [][] out, int @MinLen(1) [] sizes, int n) {
    if (n >= 0 && sizes[0] >= 0) {
      out[0] = new int[n + sizes[0]];
      @LTLengthOf(value = "out[0]", offset = "sizes[0] - 1") int k = n;
    }
  }

  // An operand of an equality test assigns an element of `cube[0]`, but reassigns neither
  // `cube[0]` nor the index, so afterward `cube[0][0]` denotes the element that was assigned, and
  // the equality gives it the same length as `saved`.
  void equalityOperandAssignsStableNestedArrayElement(
      int @MinLen(1) [] @MinLen(1) [][] cube, int[] incoming, int[] saved) {
    if ((cube[0][0] = incoming) == saved) {
      int @SameLen("saved") [] c = cube[0][0];
    }
  }

  // The index of the target reads `rows[0]`, which the assignment might assign, so afterward
  // `rows[rows[0].length]` might denote a different element than the one that was compared.
  void equalityOperandChangesItsOwnIndex(int @MinLen(1) [][] rows, int[] incoming, int[] saved) {
    if (rows[0].length < rows.length) {
      if ((rows[rows[0].length] = incoming) == saved) {
        // :: error: [assignment]
        int @SameLen("rows[rows[0].length]") [] c = saved;
      }
    }
  }

  // The index of the target reads `rows[0]`, which the assignment might assign, so afterward
  // `rows[rows[0][0]]` might denote a different element than the one that was assigned.
  void assignmentChangesItsOwnIndex(
      @IntRange(from = 0, to = 1) int @MinLen(2) [] @MinLen(1) [] rows,
      @IntRange(from = 0, to = 1) int @MinLen(1) [] b) {
    rows[rows[0][0]] = b;
    // :: error: [assignment]
    int @SameLen("b") [] c = rows[rows[0][0]];
  }

  // The same, where the SameLen fact comes from the refined type of the right-hand side.
  void assignmentChangesItsOwnIndexRefinedValue(
      @IntRange(from = 0, to = 1) int @MinLen(2) [] @MinLen(1) [] rows,
      @IntRange(from = 0, to = 1) int @MinLen(1) [] b,
      int[] d) {
    if (b.length == d.length) {
      rows[rows[0][0]] = b;
      // :: error: [assignment]
      int @SameLen("d") [] c = rows[rows[0][0]];
      // The fact about `b` and `d` is kept.
      int @SameLen("d") [] e = b;
    }
  }

  // The same, where the right-hand side is a new array.
  void newArrayAssignmentChangesItsOwnIndex(int @MinLen(1) [][] rows, int[] b) {
    if (rows[0].length < rows.length) {
      rows[rows[0].length] = new int[b.length];
      // :: error: [assignment]
      int @SameLen("rows[rows[0].length]") [] c = b;
    }
  }

  // The same, where the index calls a method that might read the assigned element.
  void assignmentTargetIndexCallsMethod(int[][] rows, int[] b) {
    if (index() < rows.length) {
      rows[index()] = b;
      // :: error: [assignment]
      int @SameLen("rows[index()]") [] c = b;
    }
  }

  // `Math.min()` reads no array element, so afterward `rows[Math.min(i, 3)]` denotes the element
  // that was assigned.
  void assignmentTargetIndexCallsMathMethod(@IndexFor("#2") int i, int[][] rows, int[] b) {
    rows[Math.min(i, 3)] = b;
    int @SameLen("b") [] c = rows[Math.min(i, 3)];
  }

  // The same, where the right-hand side is a new array.
  void newArrayTargetIndexCallsMathMethod(@IndexFor("#2") int i, int[][] rows, @NonNegative int n) {
    rows[Math.min(i, 3)] = new int[n + 1];
    @LTLengthOf("rows[Math.min(i, 3)]") int k = n;
  }

  // The same, where unboxing the index calls `Integer.intValue()`.
  void assignmentTargetIndexIsUnboxed(@IndexFor("#2") Integer i, int[][] rows, int[] b) {
    rows[i] = b;
    int @SameLen("b") [] c = rows[i];
  }

  // The same, where the index calls a method of `String` that has a parameter.
  void assignmentTargetIndexCallsStringMethod(String s, int[][] rows, int[] b) {
    // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
    rows[s.indexOf('x')] = b;
    // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
    int @SameLen("b") [] c = rows[s.indexOf('x')];
  }

  // `Math.min()` reads no array element, but its argument reads `rows[0]`, which the assignment
  // might assign.
  void assignmentTargetIndexArgumentReadsAssignedElement(int @MinLen(2) [][] rows, int[] b) {
    rows[Math.min(rows[0].length, 1)] = b;
    // :: error: [assignment]
    int @SameLen("b") [] c = rows[Math.min(rows[0].length, 1)];
  }

  // The declared type of this method makes its result an index of any array of length 2 or more,
  // even after an assignment of an array element, which discards facts about method calls.
  @org.checkerframework.dataflow.qual.Pure
  @IntRange(from = 0, to = 1) int smallIndex(int x) {
    return 0;
  }

  // The assignment writes back the value that the element already holds, so it does not change the
  // value of `smallIndex(0)`, and the fact about `rows[smallIndex(0)]` is kept.
  void selfAssignmentTargetIndexCallsMethod(int @MinLen(2) [][] rows, int[] saved) {
    if (rows[smallIndex(0)].length == saved.length) {
      rows[smallIndex(0)] = rows[smallIndex(0)];
      int @SameLen("saved") [] c = rows[smallIndex(0)];
    }
  }

  // The cast might make the assignment assign a different element than the one it reads, so it is
  // not a self-assignment.
  void narrowedTargetIndexIsNotSelfAssignment(int @MinLen(2) [][] rows, int x, int[] saved) {
    if (rows[smallIndex(x)].length == saved.length) {
      rows[smallIndex((short) x)] = rows[smallIndex(x)];
      // :: error: [assignment]
      int @SameLen("saved") [] c = rows[smallIndex(x)];
    }
  }

  // The index of the target calls `smallIndex(0)`, which might read the element that the assignment
  // assigns, so afterward `rows[smallIndex(0)]` might denote a different element than the one that
  // was compared.
  void equalityOperandTargetIndexCallsMethod(
      int @MinLen(2) [][] rows, int[] incoming, int[] saved) {
    if ((rows[smallIndex(0)] = incoming) == saved) {
      // :: error: [assignment]
      int @SameLen("saved") [] c = rows[smallIndex(0)];
    }
  }

  // A self-assignment does not change the value of `smallIndex(0)`, so the equality gives
  // `rows[smallIndex(0)]` the same length as `saved`.
  void equalityOperandSelfAssignmentTargetIndexCallsMethod(int @MinLen(2) [][] rows, int[] saved) {
    if ((rows[smallIndex(0)] = rows[smallIndex(0)]) == saved) {
      int @SameLen("saved") [] c = rows[smallIndex(0)];
    }
  }

  // The same as `equalityOperandTargetIndexCallsMethod`, where the elements are primitive, so the
  // equality does not give `cells[smallIndex(0)]` the refined type of `i`.
  void equalityOperandPrimitiveTargetIndexCallsMethod(
      int @MinLen(2) [] cells, int n, int i, int[] stable) {
    if (i < stable.length) {
      if ((cells[smallIndex(0)] = n) == i) {
        // :: error: [assignment]
        @LTLengthOf("stable") int k = cells[smallIndex(0)];
      }
    }
  }

  // The same as `assignmentTargetIndexCallsMethod`, where the target is a field whose receiver
  // reads the assigned field.
  void assignmentChangesItsOwnReceiver(Reassignment[] boxes, Reassignment h, int[] b) {
    if (h.f.length < boxes.length) {
      boxes[h.f.length].f = b;
      // :: error: [assignment]
      int @SameLen("boxes[h.f.length].f") [] c = b;
    }
  }

  // `rows[1]` denotes the same array before and after the assignment.
  void assignmentKeepsElementOnRightHandSide(int @MinLen(2) [][] rows) {
    rows[0] = rows[1];
    int @SameLen("rows[0]") [] r = rows[1];
  }

  // Assigning `cube[0][0]` does not change `other[0]`, because the types of their elements differ.
  void assignmentKeepsUnrelatedElementInType(
      int @MinLen(1) [] @MinLen(1) [][] cube, int @MinLen(1) [][][] other, int[] x) {
    if (x.length == other[0].length) {
      cube[0][0] = x;
      int @SameLen("cube[0][0]") [][] r = other[0];
    }
  }

  // The assignment does not change `cube[0]`, so the fact about `cube[0][0]` is established.
  void assignmentToStableNestedArrayElement(
      int @MinLen(1) [] @MinLen(1) [][] cube, int[] incoming) {
    cube[0][0] = incoming;
    int @SameLen("incoming") [] c = cube[0][0];
  }

  // The same as `equalityOperandChangesItsOwnIndex`, where the target is a field whose receiver
  // reads the field `f` of `h`, which might be `boxes[0]`.
  void equalityOperandChangesItsOwnReceiver(
      Reassignment[] boxes, Reassignment h, int[] incoming, int[] saved) {
    if (h.f.length < boxes.length) {
      if ((boxes[h.f.length].f = incoming) == saved) {
        // :: error: [assignment]
        int @SameLen("boxes[h.f.length].f") [] c = saved;
      }
    }
  }

  /** A sequence whose length method has a formal parameter. */
  static class Seq {
    @org.checkerframework.dataflow.qual.Pure
    @LengthOf("this") int length(int unused) {
      return 0;
    }
  }

  // The argument of the length call changes the index of the target after the assignment, so
  // afterward `rows[k]` denotes a different element than the one whose length was compared.
  void lengthCallArgumentChangesTargetIndex(Seq @MinLen(2) [] rows, Seq incoming, Seq saved) {
    int k = 0;
    if ((rows[k] = incoming).length(k = 1) == saved.length(0)) {
      // :: error: [assignment]
      @SameLen("saved") Seq c = rows[k];
    }
  }

  // The argument of the length call reassigns the target itself, so afterward `a` denotes a
  // different sequence than the one whose length was compared.
  void lengthCallArgumentReassignsTarget(Seq a, Seq incoming, Seq other, Seq saved) {
    if ((a = incoming).length((a = other).length(0)) == saved.length(0)) {
      // :: error: [assignment]
      @SameLen("saved") Seq c = a;
    }
  }

  // The argument of the length call assigns an unrelated variable, so the equality gives `rows[k]`
  // the same length as `saved`.
  void lengthCallArgumentAssignsOtherVariable(
      Seq @MinLen(2) [] rows, Seq incoming, Seq saved, int n) {
    int k = 0;
    if ((rows[k] = incoming).length(n = 1) == saved.length(0)) {
      @SameLen("saved") Seq c = rows[k];
    }
  }

  // Assigning an `int` element does not change `cells[0]`, so the equality gives `cells[0][0]` the
  // refined type of `i`.
  void equalityOperandAssignsPrimitiveElement(
      int @MinLen(1) [] @MinLen(1) [] cells, int n, int i, int[] stable) {
    if (i < stable.length) {
      if ((cells[0][0] = n) == i) {
        @LTLengthOf("stable") int k = cells[0][0];
      }
    }
  }

  // The assignment might change `cells[0]`, which is the index of its target, so the equality does
  // not give `cells[cells[0]]` the refined type of `i`.
  void equalityOperandChangesItsOwnPrimitiveIndex(
      @IntRange(from = 0, to = 1) int @MinLen(2) [] cells,
      @IntRange(from = 0, to = 1) int n,
      int i,
      int[] stable) {
    if (i < stable.length) {
      if ((cells[cells[0]] = n) == i) {
        // :: error: [assignment]
        @LTLengthOf("stable") int k = cells[cells[0]];
      }
    }
  }

  // `String.length()` does not read the assigned element, so a bound on it is established.
  void dimensionOperandIsStringLength(int @MinLen(1) [][] out, String s) {
    out[0] = new int[s.length() + 1];
    @LTLengthOf("out[0]") int k = s.length();
  }

  // The index of the target calls `String.length()`, which does not read the assigned element, so a
  // bound on the length of the new array is established.
  void targetIndexIsStringLength(int[][] out, String s, int n) {
    if (n >= 0 && s.length() < out.length) {
      out[s.length()] = new int[n + 1];
      @LTLengthOf("out[s.length()]") int k = n;
    }
  }

  // The array of the target is an element of an `int[][][]`, so assigning an element of an
  // `int[][]` does not change it.
  void targetIsStableNestedArrayElement(int @MinLen(1) [] @MinLen(1) [][] cube, int n) {
    if (n >= 0) {
      cube[0][0] = new int[n];
      @LTEqLengthOf("cube[0][0]") int k = n;
    }
  }

  static class Base {
    int[] arr = new int[0];
  }

  static final class Left extends Base {}

  static final class Right extends Base {}

  // `h` cannot be an element of `boxes`, so the assignment does not change `h.arr`.  The
  // second test establishes the bound of `h.arr.length` again, because assigning `arr` discards it.
  void selectorReadsFieldOfNonAliasingReceiver(Left[] boxes, Right h, int[] b) {
    if (h.arr.length < boxes.length) {
      boxes[h.arr.length].arr = b;
      if (h.arr.length < boxes.length) {
        int @SameLen("b") [] c = boxes[h.arr.length].arr;
      }
    }
  }

  // `h` might be an element of `boxes`, so the assignment might change `h.arr`.
  void selectorReadsFieldOfAliasingReceiver(Left[] boxes, Base h, int[] b) {
    if (h.arr.length < boxes.length) {
      boxes[h.arr.length].arr = b;
      if (h.arr.length < boxes.length) {
        // :: error: [assignment]
        int @SameLen("b") [] c = boxes[h.arr.length].arr;
      }
    }
  }

  @org.checkerframework.dataflow.qual.Pure
  @IntRange(from = 0, to = 100) int size() {
    return 1;
  }

  // The method `size()` might read `out[0]`, so no bound whose offset calls it is established.
  void dimensionOffsetCallsMethod(int @MinLen(1) [][] out, @IntRange(from = 0, to = 100) int n) {
    out[0] = new int[n + size()];
    @LTLengthOf(value = "out[0]", offset = "size() - 1")
    // :: error: [assignment]
    int k = n;
  }

  // The same, for a subtraction.
  void dimensionSubtractionOffsetCallsMethod(
      int @MinLen(1) [][] out, @IntRange(from = 100, to = 200) int n) {
    out[0] = new int[n - size()];
    @LTLengthOf(value = "out[0]", offset = "-size() - 1")
    // :: error: [assignment]
    int k = n;
  }

  // The bound on `n` that does not depend on the method call is still established.
  void dimensionBoundBesideMethodCall(
      int @MinLen(1) [][] out, @IntRange(from = 0, to = 100) int n) {
    out[0] = new int[n + size()];
    @LTEqLengthOf("out[0]") int k = n;
  }

  // The lambda might run after `rows[0]` is replaced, so within it `j` does not have the refined
  // type that names `rows[0]`.
  void lambdaRunsAfterArrayElementAssignment(int @MinLen(1) [][] rows, int j) {
    if (j >= 0 && j < rows[0].length) {
      Runnable r =
          () -> {
            // :: error: [array.access.unsafe.high.range]
            rows[0][j] = 0;
          };
      rows[0] = new int[0];
      r.run();
    }
  }

  // Reassigning `n` does not discard a refined type that names `a𐐀n`, in which the character
  // before `n` is a supplementary character (U+10400).  The identifier does not start with the
  // supplementary character, because google-java-format cannot parse such an identifier.
  void supplementaryNameKeepsRefinement(int[] a𐐀n, int i, int n) {
    if (i >= 0 && i < a𐐀n.length) {
      n = 0;
      a𐐀n[i] = 0;
    }
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] lookup(String key) {
    return this.f;
  }

  // Reassigning `n` does not discard a refined type that contains the string literal "n".
  void stringLiteralKeepsRefinement(int i, int n) {
    if (i >= 0 && i < lookup("n").length) {
      n = 0;
      lookup("n")[i] = 0;
    }
  }

  @org.checkerframework.checker.index.qual.Positive int positiveOf(int[] x) {
    return 1;
  }

  // A dimension reassigns the local variable `a`, but the array creation still assigns `a`, so a
  // bound on the new array's length is established.
  void dimensionReassignsLocalTarget(int[] a, int[] b, int n) {
    if (n >= 0 && n <= 100) {
      a = new int[positiveOf(a = b) + n];
      @LTLengthOf("a") int k = n;
    }
  }

  // A dimension reassigns the field `h.arr` but not its receiver `h`, so the array creation still
  // assigns the field that `h.arr` denotes, and a bound on the new array's length is established.
  void dimensionReassignsFieldTargetButNotItsReceiver(Holder h, int[] b, int n) {
    if (n >= 0 && n <= 100) {
      h.arr = new int[positiveOf(h.arr = b) + n];
      @LTLengthOf("h.arr") int k = n;
    }
  }

  static class StaticArray {
    static int[] arr = new int[0];
  }

  // Reading `StaticArray.arr` might initialize `StaticArray`, but the right-hand side does so
  // before it reads the field, so the assignment is a self-assignment.
  void staticFieldSelfAssignmentKeepsRefinement(int i) {
    if (i >= 0 && i < StaticArray.arr.length) {
      StaticArray.arr = StaticArray.arr;
      StaticArray.arr[i] = 0;
    }
  }

  // Both sides are the same chain of names.  Reading `SharedHolder.shared` might initialize
  // `SharedHolder`, but each side does so before it reads the field, so the assignment is a
  // self-assignment.
  void staticChainSelfAssignmentKeepsRefinement(int i) {
    if (i >= 0 && i < SharedHolder.shared.arr.length) {
      SharedHolder.shared.arr = SharedHolder.shared.arr;
      SharedHolder.shared.arr[i] = 0;
    }
  }

  static class Parent {
    Holder child = new Holder();
  }

  @org.checkerframework.checker.index.qual.Positive int positiveOfObject(Object x) {
    return 1;
  }

  // A dimension reassigns `p.child`, the receiver of the target, after the target was evaluated.
  // Afterward, `p.child.arr` denotes the field of a different object than the one that was
  // assigned, so no bound on its length is established.
  void dimensionReassignsReceiverOfFieldTarget(Parent p, Holder other, int n) {
    if (n >= 0 && n <= 100) {
      p.child.arr = new int[positiveOfObject(p.child = other) + n];
      // :: error: [assignment]
      @LTLengthOf("p.child.arr") int k = n;
    }
  }

  // An operand of an equality test reassigns `a`, which the refined type of `b` names.  That fact
  // is ignored, but the equality still gives `c`, which `a` now refers to, the same length as `b`.
  void equalityKeepsRelationshipNotNamingReassignedVariable(int[] a, int[] b, int[] c) {
    if (b.length == a.length) {
      if (b == (a = c)) {
        int @SameLen("b") [] d = c;
      }
    }
  }

  // The refined type of `b` names both `a`, which an operand of the equality test reassigns, and
  // `d`.  The equality ignores the fact about `a`, but keeps the fact about `d`.
  void equalityKeepsOtherFactOfStaleAnnotation(int[] a, int[] b, int[] c, int[] d) {
    if (b.length == a.length && b.length == d.length) {
      if (b == (a = c)) {
        int @SameLen("d") [] e = c;
      }
    }
  }

  // Reassigning the local variable `java` does not discard a refined type that names the class
  // `java.io.File`, whose package name starts with the same identifier.
  void packageNameKeepsRefinement(int i, int java) {
    if (i >= 0 && i < File.separator.length()) {
      java = 1;
      File.separator.charAt(i);
    }
  }

  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pickLong(long key) {
    return SharedHolder.shared;
  }

  // Both sides of the assignment widen the argument `0` to `long`, so the assignment is a
  // self-assignment.
  void sameConversionSelfAssignmentKeepsRefinement(int i) {
    if (i >= 0 && i < pickLong(0).arr.length) {
      pickLong(0).arr = pickLong(0).arr;
      pickLong(0).arr[i] = 0;
    }
  }

  // Only the left-hand side narrows the argument, so the assignment is not a self-assignment.
  void differentConversionIsNotSelfAssignment(int i, int x) {
    if (i >= 0 && i < pickLong(x).arr.length) {
      pickLong((short) x).arr = pickLong(x).arr;
      // :: error: [array.access.unsafe.high.range]
      pickLong(x).arr[i] = 0;
    }
  }

  // Reassigning `n` does not discard a refined type that names `né`.
  void nonAsciiNameKeepsRefinement(int[] né, int i, int n) {
    if (i >= 0 && i < né.length) {
      n = 0;
      né[i] = 0;
    }
  }

  // The dimension names the reassigned array, but `i` is at most the new array's length, because
  // the old array's length is non-negative.
  void newArrayDimensionNamesArrayKeepsConstantBound(int[] a, int i) {
    if (i >= 0) {
      a = new int[i + a.length];
      @LTEqLengthOf("a") int k = i;
    }
  }

  // A refined type that names a different array survives an array creation.
  void newArrayKeepsOtherFacts(int[] a, int[] b, int i) {
    if (i >= 0 && i < b.length) {
      a = new int[i];
      b[i] = 0;
    }
  }

  // A refined type that does not name the reassigned variable survives the reassignment.
  void refinedFactNotNamingReassignedVariable(int[] a, int[] b, int[] c, int i) {
    if (i >= 0 && i < a.length) {
      b = c;
      a[i] = 0;
    }
  }

  // A refined type of a different variable that names a different array survives.
  void refinedFactOfOtherVariableSurvives(int[] a, int[] b, int[] c, int i, int j) {
    if (i >= 0 && i < a.length && j >= 0 && j < b.length) {
      b = c;
      a[i] = 0;
      // :: error: [array.access.unsafe.high.range]
      b[j] = 0;
    }
  }

  // Reassigning `a` keeps the fact of the refined type of `i` that names `b`.
  void refinedFactKeepsFactNotNamingReassignedVariable(int[] a, int[] b, int[] c, int i) {
    if (i >= 0 && i < a.length && i < b.length) {
      a = c;
      b[i] = 0;
      // :: error: [array.access.unsafe.high]
      a[i] = 0;
    }
  }

  // Reassigning `a` keeps the fact that `b` and `d` have the same length.
  void sameLenKeepsFactNotNamingReassignedVariable(int[] a, int[] b, int[] d, int[] c) {
    if (a.length == b.length && b.length == d.length) {
      a = c;
      int @SameLen("d") [] x = b;
      // :: error: [assignment]
      int @SameLen("a") [] y = b;
    }
  }

  // Reassigning `x` keeps the fact of the refined type of `i` that names `y`.
  void lessThanKeepsFactNotNamingReassignedVariable(int x, int y, int i) {
    if (i < x && i < y) {
      x = 0;
      @LessThan("y") int j = i;
      // :: error: [assignment]
      @LessThan("x") int k = i;
    }
  }

  // The dimension calls `String.length()` on a local variable, which does not read the assigned
  // field, so a bound on the new array's length is established.
  void stringLengthDimension(String s) {
    this.f = new int[s.length() + 1];
    @LTLengthOf("this.f") int i = s.length();
  }

  @org.checkerframework.checker.index.qual.Positive int positive(int x) {
    return 1;
  }

  // The left operand of the dimension assigns `n` before the right operand reads it, so the bound
  // that is derived from the dimension describes the current value of `n`.
  void dimensionOperandAssignedBeforeRead(int size) {
    int n;
    if (size >= 0) {
      int[] a = new int[positive(n = size) + n];
      a[n] = 0;
    }
  }

  // A self-assignment does not discard a refined type that names the variable.
  void selfAssignmentKeepsRefinement(int[] a, int i) {
    if (i >= 0 && i < a.length) {
      a = a;
      a[i] = 0;
    }
  }

  // After `a = new int[n]`, `n` equals the length of `a`, whatever it was less than before.
  void newArrayOfRefinedDimension(int[] a, int n) {
    if (n >= 0 && n < a.length) {
      a = new int[n];
      // :: error: [array.access.unsafe.high]
      a[n] = 0;
    }
  }

  // An operand of the dimension is refined only by the length of the new array.
  void newArrayOfRefinedDimensionOperand(int[] a, int n) {
    if (n >= 0 && n + 5 < a.length) {
      a = new int[n + 1];
      // :: error: [array.access.unsafe.high]
      a[n + 4] = 0;
    }
  }

  // The dimension of a new array is still refined.
  void newArrayRefinesDimension(int[] a, int n) {
    if (n >= 0) {
      a = new int[n + 1];
      a[n] = 0;
    }
  }

  // An operand of an equality test reassigns `a`, which the SameLen type of the other operand `c`
  // names.  That name is about the old `a`, but the equality still proves that `c` and `b`, the new
  // value of `a`, are the same array.
  void equalityKeepsSameLenProvedByComparison(int[] a, int[] b, int[] c) {
    if (a == c) {
      if (c == (a = b)) {
        int @SameLen("c") [] x = b;
      }
    }
  }

  static final int ONE = 1;

  // The argument `value = ONE` of an annotation in an operand of an equality test is not an
  // assignment of a variable, so the equality gives `b` the same length as `a`.
  void annotationArgumentInEquality(int[] a, int[] b, int @MinLen(1) [] c, int i) {
    if (a == (b = (int @MinLen(value = ONE) []) c)) {
      if (i >= 0 && i < a.length) {
        b[i] = 0;
      }
    }
  }

  // The argument `value = ONE` of an annotation in an operand of an equality test is not an
  // assignment of a variable, so the equality gives `j` the refined type of `i`.
  void annotationArgumentInIntEquality(int[] a, int @MinLen(1) [] b, int i, int j) {
    if (i >= 0 && i < a.length) {
      if (i == (j = first(i, (int @MinLen(value = ONE) []) b))) {
        a[j] = 0;
      }
    }
  }

  int[] pickSecond(int x, int[] y) {
    return y;
  }

  int keepSecondInt(int[] x, int y) {
    return y;
  }

  // The right operand reassigns `a`, which the type of `i` names, before `j` is assigned.  So the
  // equality does not give `j` the bound of `i`, which describes the old `a`.
  void intEqualityReassignsArrayOfBound(int[] a, int[] empty, @IndexFor("#1") int i, int j) {
    if (i == (j = keepSecondInt(a = empty, 0))) {
      // :: error: [array.access.unsafe.high]
      a[j] = 0;
    }
  }

  // The right operand reassigns `empty`, which the type of `i` does not name, so the equality gives
  // `j` the bound of `i`.
  void intEqualityReassignsOtherArray(int[] a, int[] empty, @IndexFor("#1") int i, int j) {
    if (i == (j = keepSecondInt(empty = a, 0))) {
      a[j] = 0;
    }
  }

  // The right operand reassigns `a`, so the equality does not give the new `a` the same length as
  // `b`.  But the type of the old `a`, which was compared, shows that `b` has the same length as
  // `c`.
  void equalityReassignsOperandWithSameLen(int[] c, int[] b, int[] replacement) {
    int[] a = new int[c.length];
    if (a.length == (b = pickSecond(0, a = replacement)).length) {
      int @SameLen("c") [] x = b;
    }
  }

  // An operand of an equality test reassigns `n`, which the array creation `new int[n]` names.  But
  // an array creation never appears in a SameLen type, so the equality still gives `b` the same
  // length as `a`.
  void arrayCreationDoesNotPreventSameLen(
      int[] b, int[] candidate, @org.checkerframework.checker.index.qual.NonNegative int n, int i) {
    int[] a;
    if ((a = new int[n]) == (b = pickSecond(n = 1, candidate))) {
      if (i >= 0 && i < a.length) {
        b[i] = 0;
      }
    }
  }

  static class Holder {
    int[] arr;
  }

  // The refined type of `i` names `h1.arr`.  Assigning `h2.arr` might reassign it, because `h1`
  // and `h2` might be the same object.
  void refinedFieldFactThroughAlias(Holder h1, Holder h2, int i) {
    if (i >= 0 && i < h1.arr.length) {
      h2.arr = new int[0];
      // :: error: [array.access.unsafe.high.range]
      h1.arr[i] = 0;
    }
  }

  // The method reassigns the field `f`, which the refined type of the captured variable `j` names,
  // so the lambda body must not use that refined type:  it describes the old array.
  void lambdaCapturesFactAboutReassignedField(int i) {
    if (i >= 0 && i < f.length) {
      final int j = i;
      f = new int[0];
      Runnable r =
          () -> {
            // :: error: [array.access.unsafe.high.range]
            f[j] = 1;
          };
    }
  }

  // The same, where the method reassigns the field after it creates the lambda expression, which
  // might run after the reassignment.
  void lambdaCreatedBeforeFieldReassignment(Holder h, int i) {
    if (i >= 0 && i < h.arr.length) {
      final int j = i;
      Runnable r =
          () -> {
            // :: error: [array.access.unsafe.high.range]
            h.arr[j] = 1;
          };
      h.arr = new int[0];
      r.run();
    }
  }

  // The same, where another lambda expression reassigns the field.  It might run before the lambda
  // expression that uses the captured variable `j`.
  void otherLambdaReassignsFieldThatCapturedFactNames(Holder h, int[] replacement, int i) {
    if (i >= 0 && i < h.arr.length) {
      final int j = i;
      Runnable writer =
          () -> {
            h.arr = replacement;
          };
      Runnable reader =
          () -> {
            // :: error: [array.access.unsafe.high.range]
            h.arr[j] = 1;
          };
    }
  }

  // The same, where the lambda expression that reassigns the field encloses the lambda expression
  // that uses the captured variable `j`.
  void enclosingLambdaReassignsFieldThatCapturedFactNames(Holder h, int[] replacement, int i) {
    if (i >= 0 && i < h.arr.length) {
      final int j = i;
      Runnable outer =
          () -> {
            h.arr = replacement;
            Runnable inner =
                () -> {
                  // :: error: [array.access.unsafe.high.range]
                  h.arr[j] = 1;
                };
          };
    }
  }

  // The method reassigns the field `f` of the local class `L`, which the refined type of the
  // captured variable `j` names as "this.f", after the lambda expression is created.  Within the
  // method, "this.f" would denote the field `f` of `Reassignment`, but the lambda body must still
  // not use the refined type.
  void localClassFieldReassignedAfterLambdaCreation(int i) {
    class L {
      int[] f = new int[1];
      Runnable r = () -> {};

      void prepare(int k) {
        if (k >= 0 && k < this.f.length) {
          final int j = k;
          r =
              () -> {
                // :: error: [array.access.unsafe.high.range]
                this.f[j] = 1;
              };
        }
      }
    }
    L l = new L();
    l.prepare(i);
    l.f = new int[0];
    l.r.run();
  }

  // If `holder` is `boxes[0]` and its array is empty, then the assignment writes `boxes[0].arr`,
  // but afterward `boxes[holder.arr.length]` denotes `boxes[2]`, so the assignment must not give
  // `boxes[holder.arr.length].arr` a length.
  void fieldWriteChangesItsOwnSelector(Holder @MinLen(3) [] boxes, Holder holder, int n) {
    if (holder.arr.length == 0 && n >= 0) {
      boxes[holder.arr.length].arr = new int[n + 1];
      // :: error: [assignment]
      @LTLengthOf("boxes[holder.arr.length].arr") int bound = n;
      // The assignment discards the refinement of `holder.arr.length` as well.
      // :: error: [array.access.unsafe.high]
      Holder box = boxes[holder.arr.length];
    }
  }

  static class Box {
    @IntRange(from = 0, to = 10) int n;

    static @IntRange(from = 1, to = 10) int width = 1;
  }

  // The dimension reads `box.n` before it reassigns `box`, so afterward `box.n` might have a
  // different value than the one that determined the length of `out`.  The allocation must not
  // give `Box.width` a bound whose offset is `box.n - 1`.
  void dimensionReassignsVariableThatOffsetNames(Box box, Box other) {
    int[] out = new int[box.n + (box = other).width];
    // :: error: [array.access.unsafe.high]
    out[Box.width + box.n - 1] = 0;
  }

  // The dimension reads `box.n` before it reassigns `box`, so afterward
  // `sizes[box.n + Box.width]` might denote a different element than the one that determined the
  // length of `out`.  The allocation must not give that element a bound.
  void dimensionReassignsVariableInItsOwnKey(
      @NonNegative int @MinLen(21) [] sizes, Box box, Box other, int i) {
    int[] out = new int[sizes[box.n + (box = other).width]];
    if (i >= 0 && i < sizes[box.n + Box.width]) {
      // :: error: [array.access.unsafe.high.range]
      out[i] = 0;
    }
  }

  // No variable is reassigned, so the allocation gives the operand `sizes[box.n]` a bound.
  void dimensionOperandWithStableKey(@NonNegative int @MinLen(11) [] sizes, Box box, int i) {
    int[] out = new int[sizes[box.n] + 1];
    if (i >= 0 && i <= sizes[box.n]) {
      out[i] = 0;
    }
  }

  static class OuterWithField {
    int[] g;

    class InnerWithSameNamedField {
      int[] g;

      // The refined type of `i` names `OuterWithField.this.g`, which is printed as "this.g".  The
      // inner class declares its own field `g`, but the assignment must still discard the refined
      // type.
      void outerFieldWriteDiscardsRefinement(int i) {
        if (i >= 0 && i < OuterWithField.this.g.length) {
          OuterWithField.this.g = new int[0];
          // :: error: [array.access.unsafe.high.range]
          OuterWithField.this.g[i] = 0;
        }
      }
    }
  }

  static class OuterWithAliasedHolder {
    Holder h = new Holder();

    class InnerWithHolder {
      SharedHolder h = new SharedHolder();

      // The refined type of `i` names `OuterWithAliasedHolder.this.h.arr`, which is printed as
      // "this.h.arr".  In `InnerWithHolder`, that text denotes the field `arr` of a
      // `SharedHolder`, but the assignment to the field `arr` of a `Holder` must still discard the
      // refined type.
      void enclosingFieldChainDiscardsRefinement(Holder alias, int i) {
        if (i >= 0 && i < OuterWithAliasedHolder.this.h.arr.length) {
          alias.arr = new int[0];
          // :: error: [array.access.unsafe.high.range]
          OuterWithAliasedHolder.this.h.arr[i] = 0;
        }
      }
    }
  }

  static class HidingSubclass extends Reassignment {
    int[] f;

    // The field `f` that this class declares hides the inherited field `super.f`.  This class has
    // no enclosing instance, so "super.f" denotes the inherited field, and assigning `this.f` does
    // not discard a refined type that names `super.f`.
    void hidingFieldWriteKeepsInheritedFieldRefinement(int i, int[] c) {
      if (i >= 0 && i < super.f.length) {
        this.f = c;
        super.f[i] = 0;
      }
    }
  }

  static class HasLengthField {
    int length;

    // The anonymous class assigns the field `length` of `holder`, which is not the length of the
    // array `arr`, so the equality gives `j` the refined type of `i`, which names `arr.length`.
    void anonymousClassAssignsLengthField(
        int[] arr, HasLengthField holder, int i, int j, int candidate) {
      if (i < arr.length) {
        if (i
            == (j =
                first(
                    candidate,
                    new Object() {
                      {
                        holder.length = 0;
                      }
                    }))) {
          @LessThan("arr.length") int checked = j;
        }
      }
    }

    int first(int x, Object o) {
      return x;
    }

    // The `length` of an array is not the field `length`.
    void arrayLengthRefinementSurvives(int[] a, int i) {
      if (i < a.length) {
        length = 3;
        @LessThan("a.length") int j = i;
      }
    }
  }

  // The operand `sizes[box.n + (box = other).width]` of the dimension reads `box.n` before it
  // reassigns `box`, so afterward `sizes[box.n + Box.width]` might denote a different element than
  // the one that determined the length of `out`.  The allocation must not give that element a
  // bound.
  void dimensionOperandReassignsVariableInItsOwnKey(
      @NonNegative int @MinLen(21) [] sizes, Box box, Box other) {
    int[] out = new int[sizes[box.n + (box = other).width] + 1];
    // :: error: [assignment]
    @LTLengthOf("out") int k = sizes[box.n + Box.width];
  }

  // The assignment changes `rows[0].length` if it assigns `rows[0]`, so afterward
  // `rows[rows[0].length]` might denote a different row than the one that was assigned.
  void arrayElementTargetSelectorReadsElement(int @MinLen(2) [][] rows, @NonNegative int n) {
    if (rows[0].length < 2) {
      rows[rows[0].length] = new int[n + 1];
      // :: error: [assignment]
      @LTLengthOf("rows[rows[0].length]") int checked = n;
    }
  }

  // The dimension reads the length of the old `rows[0]`, which the assignment replaces, so the
  // bound that `+ 1` gives the old length is not a bound for the new `rows[0]`.
  void arrayElementTargetDimensionReadsElement(int @MinLen(1) [][] rows) {
    rows[0] = new int[rows[0].length + 1];
    // :: error: [assignment]
    @LTLengthOf("rows[0]") int checked = rows[0].length;
  }

  // The second dimension assigns `rows[0]` after the first dimension reads its length, so
  // afterward `rows[0].length` might not be at most the length of `out`.
  void laterDimensionAssignsArrayElement(int @MinLen(1) [][] rows, int[] larger) {
    int[][] out = new int[rows[0].length][(rows[0] = larger).length];
    // :: error: [assignment]
    @LTEqLengthOf("out") int n = rows[0].length;
  }

  // The same, where the second dimension is a postfix increment of the array element.
  void laterDimensionIncrementsArrayElement(@NonNegative int @MinLen(1) [] sizes) {
    int[][] out = new int[sizes[0]][sizes[0]++];
    // :: error: [assignment]
    @LTEqLengthOf("out") int checked = sizes[0];
  }

  static @NonNegative int resetSf() {
    sf = new int[10];
    return 1;
  }

  // The second dimension calls a method that assigns `sf` after the first dimension reads its
  // length.
  void laterDimensionCallAssignsField() {
    int[][] out = new int[sf.length][resetSf()];
    // :: error: [assignment]
    @LTEqLengthOf("out") int k = sf.length;
  }

  // The length of `out` is `i`, even though the second dimension calls a method that assigns an
  // array that the type of `i` names.
  void laterDimensionCallKeepsNewBound(@NonNegative int i) {
    if (i < sf.length) {
      int[][] out = new int[i][resetSf()];
      @LTEqLengthOf("out") int k = i;
    }
  }

  // The same, where `i` is an operand of the first dimension.
  void laterDimensionCallKeepsNewBoundOfOperand(@NonNegative int i) {
    if (i < sf.length) {
      int[][] out = new int[i + 1][resetSf()];
      @LTLengthOf("out") int k = i;
    }
  }

  // The second dimension creates an instance of a local class whose initializer assigns `sf` after
  // the first dimension reads its length.
  void laterDimensionLocalClassAssignsField() {
    class Resetter {
      @NonNegative int one = 1;

      {
        sf = new int[10];
      }
    }
    int[][] out = new int[sf.length][new Resetter().one];
    // :: error: [assignment]
    @LTEqLengthOf("out") int k = sf.length;
  }

  interface Left {}

  interface Right {}

  static class LeftAndRight implements Left, Right {}

  // `lefts` and `rights` might be the same `LeftAndRight[][]`.  Then the assignment changes
  // `rights[0]`, and afterward `rights[0].length` equals `lefts[0].length`.
  void arrayElementTargetDimensionReadsInterfaceAlias(
      Left @MinLen(1) [][] lefts, Right @MinLen(1) [][] rights) {
    lefts[0] = new LeftAndRight[rights[0].length + 1];
    // :: error: [assignment]
    @LTLengthOf("lefts[0]") int checked = rights[0].length;
  }

  // `n` does not depend on the assigned element, so it is less than the length of the new
  // `rows[0]`.
  void arrayElementTargetIndependentOperand(int @MinLen(1) [][] rows, @NonNegative int n) {
    rows[0] = new int[n + 1];
    @LTLengthOf("rows[0]") int checked = n;
  }

  // The type of `n` names `a[0]`, which might be the assigned element.  Nonetheless, `n` is less
  // than the length of the new `out[0]`.
  void arrayElementTargetOperandBoundNamesElement(int @MinLen(1) [][] a, int @MinLen(1) [][] out) {
    int n = a[0].length;
    out[0] = new int[n + 1];
    @LTLengthOf("out[0]") int checked = n;
  }

  // The assignment assigns an element of an `int[][]`, so it does not change `cube[0]`, which is an
  // element of an `int[][][]`.
  void nestedArrayElementTargetStableSelector(
      int @MinLen(1) [] @MinLen(1) [][] cube, @NonNegative int n) {
    cube[0][0] = new int[n + 1];
    @LTLengthOf("cube[0][0]") int checked = n;
  }

  // An `Object[][][]` is also an `Object[][]`, so `cube[0]` might be `cube` itself.  Then the
  // assignment changes `cube[0]`, and afterward `cube[0][0]` is an element of the new array.
  void nestedArrayElementTargetAliasedSelector(
      Object @MinLen(1) [] @MinLen(1) [][] cube, @NonNegative int n) {
    cube[0][0] = new Object[n + 1][0][];
    // :: error: [assignment]
    @LTLengthOf("cube[0][0]") int checked = n;
  }

  // The second dimension reassigns `n` after the first dimension reads it, so the first dimension
  // no longer denotes the length of `a`.  But the second dimension does not change `m`, and `n` was
  // positive when the first dimension read it, so `m` is less than the length of `a`.
  void laterDimensionReassignsSiblingOperand(
      @IntRange(from = 0, to = 100) int m, @IntRange(from = 1, to = 100) int n) {
    int[][] a = new int[m + n][n = 1];
    @LTLengthOf("a") int index = m;
  }

  // A pure method that might choose a holder based on the value of its argument.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pickByName(String key) {
    return SharedHolder.shared;
  }

  // Each `"" + token` calls `token.toString()`, which might return a different string each time,
  // so the two calls to `pickByName` might return different holders, and the assignment is not a
  // self-assignment.
  void stringConversionInReceiverIsNotSelfAssignment(Object token, int i, int j) {
    if (i >= 0 && i < pickByName("" + token).arr.length) {
      if (i == (j = first(i, pickByName("" + token).arr = pickByName("" + token).arr))) {
        // :: error: [array.access.unsafe.high.range]
        pickByName("" + token).arr[j] = 0;
      }
    }
  }

  // Each `"" + name` creates a different string, so the two calls to `pickByName` might return
  // different holders, if `pickByName` chooses a holder by the identity of its argument.  The
  // assignment is not a self-assignment.
  void stringConcatenationInReceiverIsNotSelfAssignment(String name, int i, int j) {
    if (i >= 0 && i < pickByName("" + name).arr.length) {
      if (i == (j = first(i, pickByName("" + name).arr = pickByName("" + name).arr))) {
        // :: error: [array.access.unsafe.high.range]
        pickByName("" + name).arr[j] = 0;
      }
    }
  }

  static final String PREFIX = "p";

  // A string concatenation that is a compile-time constant always yields the same string, so the
  // assignment is a self-assignment.
  void constantConcatenationSelfAssignmentKeepsRefinement(int i, int j) {
    if (i >= 0 && i < pickByName(PREFIX + "x").arr.length) {
      if (i == (j = first(i, pickByName(PREFIX + "x").arr = pickByName(PREFIX + "x").arr))) {
        pickByName(PREFIX + "x").arr[j] = 0;
      }
    }
  }

  // A pure method that might choose a holder based on the identity of its argument.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pickBoxed(Integer key) {
    return SharedHolder.shared;
  }

  // Each call of `pickBoxed(n)` boxes `n`, which might create a different `Integer`, so the two
  // calls might return different holders, and the assignment is not a self-assignment.
  void boxingInReceiverIsNotSelfAssignment(int n, int i, int j) {
    if (i >= 0 && i < pickBoxed(n).arr.length) {
      if (i == (j = first(i, pickBoxed(n).arr = pickBoxed(n).arr))) {
        // :: error: [array.access.unsafe.high.range]
        pickBoxed(n).arr[j] = 0;
      }
    }
  }

  // A pure method that might choose a holder based on the value of its first argument.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pickWith(int key, SharedHolder unused) {
    return SharedHolder.shared;
  }

  // Reading `Init.trigger` might initialize `Init`, whose initializer might change a variable that
  // the left-hand side has already read, so the assignment is not a self-assignment.
  void staticFieldReadInArgumentIsNotSelfAssignment(int key, int i, int j) {
    if (i >= 0 && i < pickWith(key, Init.trigger).arr.length) {
      if (i == (j = first(i, pickWith(key, Init.trigger).arr = pickWith(key, Init.trigger).arr))) {
        // :: error: [array.access.unsafe.high.range]
        pickWith(key, Init.trigger).arr[j] = 0;
      }
    }
  }

  static class Lazy {
    static {
      SharedHolder.shared = new SharedHolder();
    }

    @org.checkerframework.dataflow.qual.Pure
    static int constant() {
      return 0;
    }
  }

  // Calling `Lazy.constant()` might initialize `Lazy`, whose initializer changes
  // `SharedHolder.shared`, so the assignment is not a self-assignment.
  void staticMethodCallInReceiverIsNotSelfAssignment(int i, int j) {
    if (i >= 0 && i < at(Lazy.constant()).arr.length) {
      if (i == (j = first(i, at(Lazy.constant()).arr = at(Lazy.constant()).arr))) {
        // :: error: [array.access.unsafe.high.range]
        at(Lazy.constant()).arr[j] = 0;
      }
    }
  }

  // A pure method that might choose a holder based on the value of its second argument.
  @org.checkerframework.dataflow.qual.Pure
  SharedHolder pickWithClass(SharedHolder h, Class<?> c) {
    return h;
  }

  // A class literal is not evaluated like a qualifying expression, and it initializes no class, so
  // the assignment is a self-assignment.
  void classLiteralInReceiverKeepsRefinement(SharedHolder h, int i) {
    if (i >= 0 && i < pickWithClass(h, String[].class).arr.length) {
      pickWithClass(h, String[].class).arr = pickWithClass(h, String[].class).arr;
      pickWithClass(h, String[].class).arr[i] = 0;
    }
  }

  // The instance initializer of an anonymous class in an operand of an equality test assigns a
  // field `length`, which is not the length of the array `a`, so the equality gives `j` the refined
  // type of `i`.
  void anonymousClassInitializerWritesUnrelatedLengthField(
      int[] a, HasLengthField holder, int i, int j) {
    if (i < a.length) {
      if (i
          == (j =
              first(
                  i,
                  new Object() {
                    {
                      holder.length = 0;
                    }
                  }))) {
        @LessThan("a.length") int k = j;
      }
    }
  }

  // The instance initializer of an anonymous class in an operand of an equality test assigns its
  // own local variable `end`, not the parameter `end`, so the equality gives `j` the refined type
  // of `i`.
  void anonymousClassInitializerAssignsShadowingLocal(@LessThan("#2") int i, int end, int j) {
    if (i
        == (j =
            first(
                i,
                new Object() {
                  {
                    int end = 1;
                    end = 0;
                  }
                }))) {
      @LessThan("end") int k = j;
    }
  }

  static class ArrayAndLengthField {
    final int[] a = new int[0];

    int length;

    // The field `length` is not the length of the array `this.a`.  The class has no enclosing
    // instance, so "this.a" denotes the field `a` of this class.
    void unrelatedLengthFieldKeepsArrayLengthRefinement(int i) {
      if (i < this.a.length) {
        this.length = 3;
        @LessThan("this.a.length") int j = i;
      }
    }
  }

  // The target's index reads `box.n` before it reassigns `box`, so afterward
  // `rows[box.n + Box.width]` might denote a different element than the one that was assigned.  The
  // allocation must not give `n` a bound in terms of that element.
  void targetIndexReassignsVariableThatTargetNames(
      int @MinLen(21) [][] rows, Box box, Box other, int n) {
    if (n >= 0) {
      rows[box.n + (box = other).width] = new int[n + 1];
      // :: error: [assignment]
      @LTLengthOf("rows[box.n + Box.width]") int k = n;
    }
  }

  static class HolderA {
    int[] f = new int[0];
  }

  static class HolderB {
    int[] f = new int[0];
  }

  static class OuterWithHolder {
    HolderA h = new HolderA();

    class InnerWithHidingHolder {
      HolderB h = new HolderB();

      // The refined type of `i` names `OuterWithHolder.this.h.f`, which is printed as "this.h.f".
      // The inner class declares its own field `h`, of a different class, so "this.h.f" parses as
      // an access of the field `f` of `HolderB`.  But the assignment must still discard the
      // refined type.
      void outerChainWriteDiscardsRefinement(int i) {
        if (i >= 0 && i < OuterWithHolder.this.h.f.length) {
          OuterWithHolder.this.h.f = new int[0];
          // :: error: [array.access.unsafe.high.range]
          OuterWithHolder.this.h.f[i] = 0;
        }
      }
    }
  }

  // The left operand assigns `rows[k]` before the right operand reassigns `k`, so afterward
  // `rows[k]` might denote a different row than the one that was compared.  The equality is tested
  // with its operands in both orders, which must not affect the result.
  void equalityLaterOperandReassignsIndexOfTarget(
      int @MinLen(2) [][] rows, @IntRange(from = 0, to = 1) int k, int[] x, int i) {
    if ((rows[k] = x).length == new int[k = 1].length) {
      if (i >= 0 && i < x.length) {
        // :: error: [array.access.unsafe.high]
        rows[k][i] = 0;
      }
    }
  }

  // The right operand reads `rows[k]` after the left operand reassigns `k`, so afterward `rows[k]`
  // denotes the row whose length was compared.
  void equalityLaterOperandReadsReassignedIndex(int @MinLen(2) [][] rows, int k, int[] a, int[] b) {
    if ((b = pickSecond(k = 1, a)).length == rows[k].length) {
      int @SameLen("rows[k]") [] proof = b;
    }
  }

  static class Nest {
    Nest @MinLen(1) [] rows = new Nest[1];

    Nest[] data = new Nest[0];
  }

  // The enclosing assignment to `h.rows` is evaluated after the assignment to `h.rows[0].data`, so
  // afterward `h.rows[0].data` denotes a field of an element of the new array, not the field that
  // was assigned.
  void equalityEnclosingAssignmentChangesInnerTarget(Nest h, Nest @MinLen(1) [] x, int i) {
    if ((h.rows = (h.rows[0].data = x)) == x) {
      if (i >= 0 && i < x.length) {
        // :: error: [array.access.unsafe.high]
        h.rows[0].data[i] = null;
      }
    }
  }

  static class Chain {
    static Chain shared = new Chain();

    int[] arr = new int[0];

    @org.checkerframework.dataflow.qual.SideEffectFree
    Chain next() {
      return shared;
    }

    @org.checkerframework.dataflow.qual.Pure
    Chain self() {
      return this;
    }
  }

  // `next()` is not deterministic, so afterward `h.next().self().arr` might denote a different
  // array than the one that was assigned and compared.
  void equalityNondeterministicReceiverOfTarget(Chain h, int[] x, int i) {
    if ((h.next().self().arr = x) == x) {
      if (i >= 0 && i < x.length) {
        // :: error: [array.access.unsafe.high]
        h.next().self().arr[i] = 0;
      }
    }
  }

  // If `holder` is `boxes[0]` and its array is empty, then the assignment writes `boxes[0].arr`,
  // but afterward `boxes[holder.arr.length]` denotes `boxes[1]`, so the assignment must not give
  // `boxes[holder.arr.length].arr` the same length as `x`.
  void fieldWriteChangesItsOwnSelectorSameLen(Holder @MinLen(3) [] boxes, Holder holder, int[] x) {
    if (holder.arr.length == 0) {
      boxes[holder.arr.length].arr = x;
      // The assignment discards the refinement of `holder.arr.length` as well.
      // :: error: [array.access.unsafe.high]
      // :: error: [assignment]
      int @SameLen("x") [] y = boxes[holder.arr.length].arr;
    }
  }

  // The same, where the assignment is an operand of an equality test.
  void equalityFieldWriteChangesItsOwnSelector(Holder @MinLen(3) [] boxes, Holder holder, int[] x) {
    if (holder.arr.length == 0) {
      if ((boxes[holder.arr.length].arr = x) == x) {
        // :: error: [array.access.unsafe.high]
        // :: error: [assignment]
        int @SameLen("x") [] y = boxes[holder.arr.length].arr;
      }
    }
  }

  // If `h1` and `h2` are different objects, then the assignment does not change `h2.arr`; if they
  // are the same object, then afterward `h2.arr` is the new array.  Either way, `h1.arr` has the
  // same length as `h2.arr`.
  void newArrayOfFieldLengthKeepsSameLen(Holder h1, Holder h2) {
    h1.arr = new int[h2.arr.length];
    int @SameLen("h2.arr") [] y = h1.arr;
  }

  static class RowBox {
    int @MinLen(1) [][] rows = new int[1][0];

    static @IntRange(from = 0, to = 0) int index = 0;
  }

  // The dimension reads `box.rows` before it reassigns `box`, so afterward
  // `box.rows[RowBox.index]` might denote a different row than the one whose length the new array
  // has.  A Java expression omits the qualifier `(box = other)` of the static field `index`.
  void newArrayLengthSourceReassignsItsReceiver(RowBox box, RowBox other) {
    int[] out = new int[box.rows[(box = other).index].length];
    // :: error: [assignment]
    int @SameLen("box.rows[RowBox.index]") [] y = out;
  }

  // The right-hand side reads `box.rows` before it reassigns `box`, so afterward
  // "box.rows[RowBox.index]" might not name the array that `out` is.
  void assignmentSourceReassignsItsReceiver(RowBox box, RowBox other) {
    int[] out = box.rows[(box = other).index];
    // :: error: [assignment]
    int @SameLen("box.rows[RowBox.index]") [] y = out;
  }

  void assignmentSourceKeepsSameLen(RowBox box) {
    int[] out = box.rows[RowBox.index];
    int @SameLen("box.rows[RowBox.index]") [] y = out;
  }

  static int[] two = new int[2];

  static int[] empty = new int[0];

  @Pure
  static int[] chooseByLength(int[] x) {
    return x.length == 1 ? two : empty;
  }

  // The assignment changes the argument of the method call, which therefore might return an array
  // of a different length afterward.
  void newArrayLengthOfMethodCallOnAssignedField(Holder h) {
    h.arr = new int[chooseByLength(h.arr).length];
    // :: error: [assignment]
    int @SameLen("chooseByLength(h.arr)") [] y = h.arr;
  }

  // The outer assignment writes `a` after its right-hand side does, so after the equality test `a`
  // has the same length as `b`.
  void equalityFinalAssignmentOverwritesWriteInRhs(int[] a, int[] b, int[] other, int[] x) {
    if ((a = pickSecond((a = other).length, x)) == b) {
      int @SameLen("b") [] proof = a;
    }
  }

  static class Sized {
    public @LengthOf("this") int size(Object ignored) {
      throw new RuntimeException();
    }
  }

  // The argument of the length method reassigns `m` after the receiver `(m = x)` is evaluated, so
  // afterward `m` does not denote the object whose length was compared.
  @SuppressWarnings("anno.on.irrelevant")
  void lengthMethodArgumentReassignsReceiverTarget(Sized m, Sized x, Sized other) {
    if ((m = x).size(m = other) == x.size(x)) {
      // :: error: [assignment]
      @SameLen("x") Sized s = m;
    }
  }

  // The left operand reads `j` before the right operand reassigns it, so the comparison must not
  // give `i` a bound whose offset is `j + 1`, which afterward names the new value.  (The strict
  // comparison adds 1 to the offset `j`.)
  void comparisonRightOperandReassignsAddend(
      int[] a, @NonNegative @LTLengthOf("#1") int n, @NonNegative int i, @NonNegative int j) {
    if (i + j < (j = n)) {
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "j + 1") int x = i;
    }
  }

  @LTEqLengthOf("#1") int limit(int[] x, int[] ignored) {
    return x.length;
  }

  // The right operand reassigns `a` after the type of `i`, which names `a`, was computed.  But the
  // type of the right operand names only `b`, so the comparison still bounds `i` by the length of
  // `b`.
  void comparisonKeepsBoundOfOperandThatIsNotStale(
      int[] a, int[] b, int[] shorter, @NonNegative int i) {
    if (i < a.length) {
      if (i < limit(b, a = shorter)) {
        b[i] = 0;
        // :: error: [array.access.unsafe.high]
        a[i] = 0;
      }
    }
  }

  @LTLengthOf("#1") int bound(int[] x, int ignored) {
    throw new RuntimeException();
  }

  // The left operand reassigns `i` before the right operand reads it, so the comparison bounds the
  // new value of `i`.
  void comparisonLeftOperandReassignsRightOperand(
      int[] a, @NonNegative int i, @NonNegative int start) {
    if (bound(a, i = start) > i) {
      a[i] = 0;
    }
    if (bound(a, i = start) >= i) {
      a[i] = 0;
    }
  }

  // The right operand reassigns `i` after the left operand reads it, so the comparison does not
  // bound the new value of `i`.
  void comparisonRightOperandReassignsLeftOperand(
      int[] a, @NonNegative int i, @NonNegative int start) {
    if (i < bound(a, i = start)) {
      // :: error: [array.access.unsafe.high]
      a[i] = 0;
    }
  }

  // The right operand of the comparison reassigns `n` after the left operand reads it, so the
  // comparison must not refine `n`, which is 1 afterward.
  void inequalityReassignsComparedVariable(int[] a, int n) {
    if (n >= 0 && n < a.length) {
      if (n != a.length - (n = 1)) {
        // :: error: [array.access.unsafe.high.constant]
        a[n + 1] = 0;
      }
    }
  }

  // The left operand reassigns `a` before the right operand reads `a.length`, so the type of
  // `a.length` describes the new array, and the comparison bounds `n` by its length.
  void comparisonLeftOperandReassignsArray(int[] a, int[] b, int n) {
    if (n >= 0 && n < 100) {
      if (n + positiveOf(a = b) < a.length) {
        a[n] = 0;
      }
    }
  }

  static class OuterWithLength {
    int end = 0;

    OuterWithLength s = this;

    @org.checkerframework.dataflow.qual.Pure
    int length() {
      return end;
    }

    class InnerWithStringField {
      String s = "";

      int[][] rows = new int[][] {new int[5], new int[0]};

      // The refined type of `n` names `this.rows[OuterWithLength.this.s.length()]`, which is
      // printed as "this.rows[this.s.length()]".  The inner class declares its own field `s` of
      // type `String`, so "this.s.length()" parses as a call of `String.length()`.  But
      // `OuterWithLength.length()` reads the field `end`, so the assignment must discard the
      // refined type.  Nothing bounds the index `OuterWithLength.this.s.length()` itself.
      void outerFieldWriteDiscardsRefinementThroughLength(int n) {
        // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
        if (n >= 0 && n < this.rows[OuterWithLength.this.s.length()].length) {
          OuterWithLength.this.end = 1;
          // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
          // :: error: [array.access.unsafe.high.range]
          this.rows[OuterWithLength.this.s.length()][n] = 0;
        }
      }
    }
  }

  // An operand of an equality test reassigns `a`, which the refined type of `b` names.  The
  // equality still gives `b` and `c` the same length:  they are the same array.
  void equalityKeepsSameLenOfCurrentExpressions(int[] a, int[] b, int[] c) {
    if (b.length == a.length) {
      if (b == (a = c)) {
        int @SameLen("b") [] d = c;
      }
    }
  }

  static class Rows {
    int @MinLen(1) [][] rows = new int[][] {new int[0]};

    @org.checkerframework.dataflow.qual.Pure
    static @IntRange(from = 0, to = 0) int zero() {
      return 0;
    }
  }

  // The left operand reads `holder.rows` before it reassigns `holder`, so afterward
  // `holder.rows[Rows.zero()]` might denote a different array than the one that was compared.  The
  // equality must not give it the same length as `b`.
  void equalityOperandReassignsReceiverOfItsOwnSequence(Rows holder, Rows other, int[] b) {
    if (holder.rows[(holder = other).zero()].length == b.length) {
      // :: error: [assignment]
      int @SameLen("holder.rows[Rows.zero()]") [] out = b;
    }
  }

  static class SharedArr {
    static int[] shared = new int[0];

    int[] arr = new int[0];
  }

  // An operand of an inequality test reassigns `h`, which a fact of the refined type of `i` names.
  // The inequality still refines `i` using its fact about `SharedArr.shared`.
  void inequalityKeepsFactNotNamingReassignedVariable(SharedArr h, SharedArr other, int i) {
    if (i <= h.arr.length && i <= SharedArr.shared.length) {
      if (i != (h = other).shared.length) {
        @LTLengthOf("SharedArr.shared") int k = i;
      }
    }
  }

  @org.checkerframework.checker.index.qual.PolyIndex int same(@org.checkerframework.checker.index.qual.PolyIndex int x, int unused) {
    return x;
  }

  // The comparison reads `j` before the right operand reassigns it, so the equality must not give
  // the new value of `j` the refined type of `i`.
  void equalityReassignsDestination(int[] a, int i, @NonNegative int j) {
    if (i >= 0 && i < a.length) {
      if (j == same(i, j = 100)) {
        // :: error: [array.access.unsafe.high.constant]
        a[j] = 0;
      }
    }
  }

  // If `holder` is `boxes[0]`, then the assignment writes `boxes[0].arr`, after which
  // `boxes[holder.arr.length]` denotes `boxes[2]`.  The length of the new array must not be stored
  // for `boxes[holder.arr.length].arr`.
  void fieldWriteChangesItsOwnSelectorConstantLength(Holder @MinLen(3) [] boxes, Holder holder) {
    if (holder.arr.length == 0) {
      boxes[holder.arr.length].arr = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      boxes[holder.arr.length].arr[1] = 0;
    }
  }

  // The local variable `java` is not the package `java` in the qualified name `java.io.File`, so
  // reassigning it does not discard the refined type of `i`.
  void localNamedLikePackageKeepsRefinement(int i) {
    int java = 0;
    if (i >= 0 && i < File.separator.length()) {
      java = 1;
      File.separator.charAt(i);
    }
  }

  static class Select {}

  static class Picker {
    @org.checkerframework.dataflow.qual.Pure
    @IntRange(from = 0, to = 0) int Select() {
      return 0;
    }
  }

  // The local variable `Reassignment` obscures the class `Reassignment`, so
  // `Reassignment.Select()` is a call of a method of the local variable, not a use of the class
  // `Reassignment.Select`.  Reassigning the local variable must discard the refined type of `n`.
  void localNamedLikeClassWithMethodCall(
      int @MinLen(1) [][] rows, Picker Reassignment, Picker other, int n) {
    if (n >= 0 && n < rows[Reassignment.Select()].length) {
      Reassignment = other;
      // :: error: [array.access.unsafe.high.range]
      rows[Reassignment.Select()][n] = 0;
    }
  }

  // The method writes the field `h.arr` after the outer lambda expression creates the inner one
  // and before the inner one runs, so the inner lambda body must not use the refined type of `j`.
  void methodWritesFieldBetweenNestedLambdas(Holder h, int i) {
    java.util.function.Supplier<Runnable> outer =
        () -> {
          if (i >= 0 && i < h.arr.length) {
            final int j = i;
            return () -> {
              // :: error: [array.access.unsafe.high.range]
              h.arr[j] = 1;
            };
          }
          return () -> {};
        };
    Runnable inner = outer.get();
    h.arr = new int[0];
    inner.run();
  }

  // The refined type of `j` names `h.f`, where `h` is a `HolderA`.  At the write of `a.f`, the
  // name `h` denotes a different local variable, a `HolderB`.  The write must still discard the
  // refined type of `j`.
  void laterBlockReusesLocalName(HolderA a, HolderB b, int i) {
    Runnable r = () -> {};
    {
      final HolderA h = a;
      if (i >= 0 && i < h.f.length) {
        final int j = i;
        r =
            () -> {
              // :: error: [array.access.unsafe.high.range]
              h.f[j] = 1;
            };
      }
    }
    {
      HolderB h = b;
      a.f = new int[0];
    }
    r.run();
  }

  // The refined type of `j` names `rows[h.length()]`, where `h` is an `OuterWithLength`, whose
  // method `length()` reads the field `end`.  At the write of `o.end`, the name `h` denotes a
  // different local variable, a `String`, so "h.length()" parses as a call of `String.length()`.
  // The write must still discard the refined type of `j`.
  void laterBlockReusesLocalNameAsString(int[][] rows, OuterWithLength o, int i) {
    Runnable r = () -> {};
    {
      final OuterWithLength h = o;
      // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
      if (i >= 0 && i < rows[h.length()].length) {
        final int j = i;
        r =
            () -> {
              // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
              // :: error: [array.access.unsafe.high.range]
              rows[h.length()][j] = 1;
            };
      }
    }
    {
      String h = "";
      o.end = 1;
    }
    r.run();
  }

  // A method of a local class refines the captured variable `j`, creates a lambda expression that
  // uses `j`, then writes the field `h.arr` that the refined type of `j` names, then runs the
  // lambda expression.
  void localClassMethodWritesFieldAfterLambdaCreation(Holder h, int i) {
    final int j = i;
    class L {
      void go() {
        if (j >= 0 && j < h.arr.length) {
          Runnable r =
              () -> {
                // :: error: [array.access.unsafe.high.range]
                h.arr[j] = 1;
              };
          h.arr = new int[0];
          r.run();
        }
      }
    }
    new L().go();
  }

  // A method of a local class uses the captured variable `j`, then writes the field `h.arr` that
  // the refined type of `j` names.  When the method runs a second time, `j` might not be an index
  // of the new array.
  void localClassMethodWritesFieldAfterUse(Holder h, int i) {
    if (i >= 0 && i < h.arr.length) {
      final int j = i;
      class L {
        void go() {
          // :: error: [array.access.unsafe.high.range]
          h.arr[j] = 1;
          h.arr = new int[0];
        }
      }
      L l = new L();
      l.go();
      l.go();
    }
  }

  // The test refines the captured variable `j` after its initialization, so its refined type is in
  // the store where the local class is declared, not in its initial value.  The method writes the
  // field `h.arr` that the refined type names before it calls the method of the local class.
  void localClassCapturesRefinementOfLaterReassignedField(Holder h, int i) {
    final int j = i;
    if (j >= 0 && j < h.arr.length) {
      class L {
        void go() {
          // :: error: [array.access.unsafe.high.range]
          h.arr[j] = 1;
        }
      }
      h.arr = new int[0];
      new L().go();
    }
  }

  // The same, for an anonymous class.
  void anonymousClassCapturesRefinementOfLaterReassignedField(Holder h, int i) {
    final int j = i;
    if (j >= 0 && j < h.arr.length) {
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [array.access.unsafe.high.range]
              h.arr[j] = 1;
            }
          };
      h.arr = new int[0];
      r.run();
    }
  }

  // A local class keeps the refined type of a captured variable if the method does not reassign a
  // variable that the type names.
  void localClassKeepsRefinementOfCapturedVariable(Holder h, int i) {
    final int j = i;
    if (j >= 0 && j < h.arr.length) {
      class L {
        void go() {
          h.arr[j] = 1;
        }
      }
      new L().go();
    }
  }

  static class StaticArrayField {
    static int[] a = new int[1];
  }

  // A method of a local class writes the field `StaticArrayField.a`, which the refined type of the
  // captured variable `j` names, and then creates a lambda expression that uses `j`.
  void localClassMethodWritesStaticFieldBeforeLambdaCreation(int i) {
    if (i >= 0 && i < StaticArrayField.a.length) {
      final int j = i;
      class L {
        Runnable make() {
          StaticArrayField.a = new int[0];
          return () -> {
            // :: error: [array.access.unsafe.high.range]
            StaticArrayField.a[j] = 1;
          };
        }
      }
      new L().make().run();
    }
  }

  static class OuterWithHolderB {
    HolderB h = new HolderB();

    // The lambda expression captures `j`, whose refined type names "this.h.f", in the local class
    // `L`, whose field `h` is a `HolderA`.  The enclosing method writes `alias.f`, which might be
    // `this.h.f` of `L`, though in `OuterWithHolderB` "this.h.f" names a field of a `HolderB`.  The
    // write must discard the refined type of `j`.
    void localClassFieldHidesOuterField(HolderA alias, int i) {
      final int j = i;
      class L {
        HolderA h = alias;

        Runnable prepare() {
          if (j >= 0 && j < this.h.f.length) {
            return () -> {
              // :: error: [array.access.unsafe.high.range]
              this.h.f[j] = 1;
            };
          }
          return () -> {};
        }
      }
      Runnable r = new L().prepare();
      alias.f = new int[0];
      r.run();
    }
  }

  static class WithLengthField {
    int length = 0;
  }

  // The refined type of `j` names `rows[h.length]`, where `h` is a `WithLengthField`.  At the write
  // of `alias.length`, the name `h` denotes a different local variable, an array, so "h.length"
  // parses as the length of an array.  The write must still discard the refined type of `j`.
  void laterBlockReusesLocalNameAsArray(int[][] rows, WithLengthField alias, int i) {
    Runnable r = () -> {};
    {
      final WithLengthField h = alias;
      // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
      if (i >= 0 && i < rows[h.length].length) {
        final int j = i;
        r =
            () -> {
              // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
              // :: error: [array.access.unsafe.high.range]
              rows[h.length][j] = 1;
            };
      }
    }
    {
      int[] h = new int[0];
      alias.length = 1;
    }
    r.run();
  }

  static class Limits {
    // Not a compile-time constant, so the Value Checker does not know its value.
    static final int LIMIT = new Object().hashCode();

    static final int ZERO = 0;
  }

  Limits limits(int x, int y) {
    return new Limits();
  }

  Limits limitsOfArray(int x, int[] y) {
    return new Limits();
  }

  // The right operand reassigns `i` after the left operand reads it, so the comparison does not
  // bound the new value of `i`.  The right operand also reassigns `end`, which the type of `i`
  // names.
  void lessThanRightOperandReassignsLeftOperand(int i, int end) {
    if (i < end) {
      if (i < limits(i = 100, end = 0).LIMIT) {
        // :: error: [assignment]
        @LessThan("Limits.LIMIT") int k = i;
      }
    }
  }

  // The same, for a non-strict comparison.
  void lessThanOrEqualRightOperandReassignsLeftOperand(int i, int end) {
    if (i < end) {
      if (i <= limits(i = 100, end = 0).LIMIT) {
        // :: error: [assignment]
        @LessThan("Limits.LIMIT + 1") int k = i;
      }
    }
  }

  // The left operand reassigns `i` before the right operand reads it, so the comparison bounds the
  // new value of `i`.
  void lessThanLeftOperandReassignsRightOperand(int i, int j) {
    if (limits(i = j, 0).LIMIT > i) {
      @LessThan("Limits.LIMIT") int k = i;
    }
  }

  // The right operand reassigns `end`, which the type of `i` names, but not `i` itself, so the
  // comparison bounds `i`.
  void lessThanKeepsBoundOfUnchangedOperand(int i, int end) {
    if (i < end) {
      if (i < limits(3, end = 0).LIMIT) {
        @LessThan("Limits.LIMIT") int k = i;
      }
    }
  }

  // The subtraction reads `x` before the right operand reassigns it, so the bound of the new `x`,
  // which names `a`, does not bound `y`.
  void subtrahendNotRefinedByReassignedMinuend(int[] a, int[] b, int[] c, int x, int y, int t) {
    if (x < b.length && t < a.length) {
      if (x - y >= limitsOfArray(x = t, b = c).ZERO) {
        // :: error: [assignment]
        @LTLengthOf("a") int k = y;
      }
    }
  }

  // The same, for a strict comparison.
  void subtrahendNotRefinedByReassignedMinuendStrict(
      int[] a, int[] b, int[] c, int x, int y, int t) {
    if (x < b.length && t < a.length) {
      if (x - y > limitsOfArray(x = t, b = c).ZERO) {
        // :: error: [assignment]
        @LTLengthOf("a") int k = y;
      }
    }
  }

  // The type of `limit` names both `a`, which the right operand reassigns, and `b`.  The comparison
  // ignores the fact about `a`, but uses the fact about `b`.
  void comparisonKeepsOtherFactOfStaleAnnotation(
      int[] a, int[] b, int[] shorter, @NonNegative int i, int limit) {
    if (limit < a.length && limit < b.length) {
      if (limit > i + positiveOf(a = shorter)) {
        b[i] = 0;
        // :: error: [array.access.unsafe.high]
        a[i] = 0;
      }
    }
  }

  // The same, for a non-strict comparison.
  void nonStrictComparisonKeepsOtherFactOfStaleAnnotation(
      int[] a, int[] b, int[] shorter, @NonNegative int i, int limit) {
    if (limit < a.length && limit < b.length) {
      if (limit >= i + positiveOf(a = shorter)) {
        b[i] = 0;
        // :: error: [array.access.unsafe.high]
        a[i] = 0;
      }
    }
  }

  // The outer assignment writes `h.arr` after its right-hand side does, and nothing reassigns `h`,
  // so after the equality test `h.arr` has the same length as `x`.
  void equalityFinalAssignmentOverwritesFieldWriteInRhs(Holder h, int[] x) {
    if ((h.arr = (h.arr = x)) == x) {
      int @SameLen("x") [] proof = h.arr;
    }
  }

  // The right-hand side reassigns `h` after the target `h.arr` was evaluated, so afterward `h.arr`
  // denotes a field of a different object.
  void equalityRhsReassignsReceiverOfTarget(Holder h, Holder other, int[] x) {
    if ((h.arr = pickSecond(positiveOfObject(h = other), x)) == x) {
      // :: error: [assignment]
      int @SameLen("x") [] proof = h.arr;
    }
  }

  @LTLengthOf("#1") Integer boxedBound(int[] x, int ignored) {
    throw new RuntimeException();
  }

  // The left operand, which the comparison unboxes, reassigns `i` before the right operand reads
  // it, so the comparison bounds the new value of `i`.
  void comparisonBoxedLeftOperandReassignsRightOperand(
      int[] a, @NonNegative int i, @NonNegative int start) {
    if (boxedBound(a, i = start) > i) {
      a[i] = 0;
    }
    if ((boxedBound(a, i = start)) >= i) {
      a[i] = 0;
    }
  }

  // The right operand, which the comparison unboxes, reassigns `i` after the left operand reads it,
  // so the comparison does not bound the new value of `i`.
  void comparisonBoxedRightOperandReassignsLeftOperand(
      int[] a, @NonNegative int i, @NonNegative int start) {
    if (i < boxedBound(a, i = start)) {
      // :: error: [array.access.unsafe.high]
      a[i] = 0;
    }
  }

  @Pure
  int sizeAt(int index) {
    return index;
  }

  // The left operand, a postfix increment, reassigns `k` before the right operand reads it, so the
  // comparison bounds the value that `sizeAt(k)` has afterward.
  void comparisonPostfixLeftOperandReassignsArgumentOfRightOperand(int[] a, int k) {
    if (k < a.length) {
      if (k++ > sizeAt(k)) {
        @LTLengthOf("a") int x = sizeAt(k);
      }
    }
  }

  // The right operand, a postfix increment, reassigns `k` after the left operand reads it, so the
  // comparison does not bound the value that `sizeAt(k)` has afterward.
  void comparisonPostfixRightOperandReassignsArgumentOfLeftOperand(int[] a, int k) {
    if (k < a.length) {
      if (sizeAt(k) < k++) {
        // :: error: [assignment]
        @LTLengthOf("a") int x = sizeAt(k);
      }
    }
  }

  int @SameLen("#2") [] sameLenAsSecond(int x, int[] y) {
    throw new RuntimeException();
  }

  // The assignment writes `h.arr` after its right-hand side does, and nothing reassigns `h`, so
  // afterward `h.arr` has the same length as `x`.
  void finalAssignmentOverwritesFieldWriteInRhs(Holder h, int[] other, int[] x) {
    h.arr = sameLenAsSecond((h.arr = other).length, x);
    int @SameLen("h.arr") [] proof = x;
  }

  // The right-hand side reassigns `h` after the target `h.arr` was evaluated, so afterward `h.arr`
  // denotes a field of a different object.
  void rhsReassignsReceiverOfTarget(Holder h, Holder other, int[] x) {
    h.arr = sameLenAsSecond(positiveOfObject(h = other), x);
    // :: error: [assignment]
    int @SameLen("h.arr") [] proof = x;
  }

  // The target's index reads `box.n` before it reassigns `box`, so afterward
  // `rows[box.n + Box.width]` might denote a different element than the one that was assigned.
  void targetReassignsItsOwnSelectorSameLen(
      int @MinLen(21) [][] rows, Box box, Box other, int[] x) {
    rows[box.n + (box = other).width] = x;
    // :: error: [assignment]
    int @SameLen("rows[box.n + Box.width]") [] proof = x;
  }
}
