// Test case for https://github.com/typetools/checker-framework/issues/8621 .
// Reassigning a variable must not leave a type that names it unchanged.  After the reassignment,
// such a type would describe the new value of the variable, not the value for which the type was
// established.
// * A refined type that names the reassigned variable is discarded.
// * An assignment that might make the declared type of a local variable, formal parameter, or
//   pattern variable false is an error.

import java.io.File;
import java.util.List;
import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LTOMLengthOf;
import org.checkerframework.checker.index.qual.LengthOf;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NegativeIndexFor;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.checker.index.qual.SearchIndexFor;
import org.checkerframework.checker.index.qual.SubstringIndexFor;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.MinLen;

public class Reassignment {

  int[] f;

  int[] g;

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

  // The declared type of the parameter `i` names the parameter `a`.
  void declaredParameterNamesParameter(@IndexFor("#2") int i, int[] a, int[] c) {
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The declared type of the parameter `i` names the field `f`.
  void declaredParameterNamesField(@IndexFor("f") int i, int[] c) {
    // :: error: [reassignment.invalidates.type]
    f = c;
    f[i] = 0;
  }

  // The refined type of `i` names the field `f`, which is reassigned.
  void refinedFieldFact(int i, int[] c) {
    if (i >= 0 && i < f.length) {
      f = c;
      // :: error: [array.access.unsafe.high.range]
      f[i] = 0;
    }
  }

  // The declared type of the outer array `matrix` is unaffected, but the declared type of its
  // components names `a`.
  void declaredNestedSameLen(
      int[] a, int[] b, int[] c, int @SameLen("#3") [] @SameLen("#1") [] matrix) {
    // :: error: [reassignment.invalidates.type]
    a = b;
  }

  // A local variable declared in an earlier case of a switch expression is in scope, but it has no
  // value if execution cannot fall through from that case.
  int declaredInEarlierCaseOfSwitchExpression(int[] a, int[] c, int n) {
    return switch (n) {
      case 0:
        @LTEqLengthOf("a") int i = a.length;
        yield i;
      default:
        a = c;
        yield 0;
    };
  }

  // The same, for a switch statement.
  void declaredInEarlierCaseOfSwitchStatement(int[] a, int[] c, int n) {
    switch (n) {
      case 0:
        @LTEqLengthOf("a") int i = a.length;
        break;
      default:
        a = c;
    }
  }

  // Execution can fall through from the case that initializes `i` to the next case, but not to the
  // last one.
  void declaredInEarlierCaseThatFallsThrough(int[] a, int[] c, int n) {
    switch (n) {
      case 0:
        @LTEqLengthOf("a") int i = a.length;
      case 1:
        // :: error: [reassignment.invalidates.type]
        a = c;
        break;
      default:
        a = c;
    }
  }

  // Execution cannot fall through from the case that initializes `i`, but a later case that assigns
  // `i` falls through to the reassignment.
  void assignedInLaterCaseThatFallsThrough(int[] a, int[] c, int n) {
    switch (n) {
      case 0:
        @LTEqLengthOf("a") int i = a.length;
        break;
      case 1:
        i = a.length;
      default:
        // :: error: [reassignment.invalidates.type]
        a = c;
    }
  }

  // An assignment in a case that falls through to the case of the reassignment gives `i` a value.
  void assignedInCaseThatFallsThrough(int[] a, int[] c, int n) {
    switch (n) {
      case 0:
        @LTEqLengthOf("a") int i;
        break;
      case 1:
        i = a.length;
      default:
        // :: error: [reassignment.invalidates.type]
        a = c;
    }
  }

  // `i` is declared in the initializer of a basic `for` loop and has no value at the reassignment.
  void declaredInForInitializerUnassigned(int[] a, int[] c, boolean flag) {
    for (@LTEqLengthOf("a") int i; flag; ) {
      a = c;
      break;
    }
  }

  // An earlier iteration of the loop might have given `i` a value.
  void declaredInForInitializerAssignedInBody(int[] a, int[] c, boolean flag) {
    for (@LTEqLengthOf("a") int i; flag; ) {
      // :: error: [reassignment.invalidates.type]
      a = c;
      i = a.length;
    }
  }

  // The reassignment of `a` completes before the assignment of `i`, which gives `i` its first
  // value.
  void assignmentCompletesAfterReassignment(int[] a, int[] c) {
    @LTEqLengthOf("a") int i;
    i = (a = c) == null ? a.length : a.length;
  }

  // The declared type of the local variable `i` names the local variable `a`.
  void declaredLocal(int[] a, int[] c) {
    if (a.length == 0) {
      return;
    }
    @IndexFor("a") int i = a.length - 1;
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The offset in the declared type of `i` names the parameter `k`.
  void declaredOffset(
      @NonNegative @LTLengthOf(value = "#2", offset = "#3") int i, int[] a, @NonNegative int k) {
    // :: error: [reassignment.invalidates.type]
    k = 100;
    a[i + k] = 0;
  }

  // The Less Than Checker refines `i` to `@LessThan("limit")`, and the declared type of `limit`
  // names `a`, which `a = c` reassigned before `limit` was compared to the length of the new array.
  void declaredLimitThroughLessThan(@LTEqLengthOf("#2") int limit, int[] a, int[] c) {
    // :: error: [reassignment.invalidates.type]
    a = c;
    int i = a.length;
    if (limit > i) {
      a[i] = 0;
    }
  }

  // The declared type of `b` names `a`.
  void declaredSameLen(int[] a, int @SameLen("#1") [] b, int[] c) {
    // :: error: [reassignment.invalidates.type]
    a = c;
    int @SameLen("a") [] x = b;
  }

  // The declared type of `i` names `j`.
  void declaredLessThan(@LessThan("#2") int i, int j) {
    // :: error: [reassignment.invalidates.type]
    j = 0;
    @LessThan("j") int k = i;
  }

  // An increment of a variable that a declared type names is an error, because the new value is
  // expressed in terms of the old one.
  void declaredIncrement(
      @NonNegative @LTLengthOf(value = "#2", offset = "#3") int i, int[] a, int k) {
    // :: error: [reassignment.invalidates.type]
    k++;
    // :: error: [reassignment.invalidates.type]
    k += 2;
  }

  // The new value is expressed in terms of the old value of the reassigned variable.
  void declaredInTermsOfOldValue(@LessThan("#2") int i, int j) {
    // :: error: [reassignment.invalidates.type]
    j = j + 1;
  }

  // The declared type of the pattern variable `i` names `a`.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariable(Object o, int[] a, int[] c) {
    if (o instanceof @IndexFor("a") Integer i) {
      // :: error: [reassignment.invalidates.type]
      a = c;
      a[i] = 0;
    }
  }

  // The pattern variable `i` is in scope after an `if` statement that cannot complete normally
  // when the pattern does not match.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterIf(Object o, int[] a, int[] c) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      return;
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The pattern variable `i` is in scope in the right operand of `&&`.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  boolean declaredPatternVariableInCondition(Object o, int[] a, int[] c) {
    // :: error: [reassignment.invalidates.type]
    return o instanceof @IndexFor("a") Integer i && (a = c).length > i;
  }

  // The pattern variable `i` is in scope in the right operand of `||` if the left operand is a
  // negated pattern match.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  boolean declaredPatternVariableAfterNegatedOr(Object o, int[] a, int[] c) {
    // :: error: [reassignment.invalidates.type]
    return !(o instanceof @IndexFor("a") Integer i) || (a = c).length > i;
  }

  // The pattern variable `i` is in scope in the else branch of a negated pattern match.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableInNegatedElse(Object o, int[] a, int[] c) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      return;
    } else {
      // :: error: [reassignment.invalidates.type]
      a = c;
    }
  }

  // The pattern variable `i` is in scope in the body of the loop.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableInLoop(Object o, int[] a, int[] c) {
    while (o instanceof @IndexFor("a") Integer i) {
      // :: error: [reassignment.invalidates.type]
      a = c;
    }
  }

  // The `break` statements exit the inner loop and the switch, so the outer loop ends only when the
  // pattern matches.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterLoopWithInnerBreak(Object o, int[] a, int[] c, boolean b) {
    while (!(o instanceof @IndexFor("a") Integer i)) {
      while (b) {
        break;
      }
      switch (c.length) {
        case 0:
          break;
        default:
          b = !b;
      }
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The pattern variable `i` is in scope after a `do` loop.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterDo(Object o, int[] a, int[] c) {
    do {
      o = new Object();
    } while (!(o instanceof @IndexFor("a") Integer i));
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The pattern variable `i` is in scope after a `for` loop.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterFor(Object o, int[] a, int[] c) {
    for (; !(o instanceof @IndexFor("a") Integer i); ) {
      o = new Object();
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // Neither branch of the nested `if` statement can complete normally.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterNestedIf(Object o, int[] a, int[] c, boolean b) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      if (b) {
        return;
      } else {
        throw new Error();
      }
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The nested loop cannot complete normally.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterInfiniteLoop(Object o, int[] a, int[] c, boolean b) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      while (true) {
        b = !b;
      }
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The nested `switch` statement cannot complete normally.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterSwitch(Object o, int[] a, int[] c, int n) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      switch (n) {
        case 0:
          return;
        default:
          throw new Error();
      }
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // The nested `try` statement cannot complete normally.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableAfterTry(Object o, int[] a, int[] c) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      try {
        return;
      } catch (RuntimeException e) {
        throw e;
      }
    }
    // :: error: [reassignment.invalidates.type]
    a = c;
    a[i] = 0;
  }

  // A `double` represents every `int` exactly, so the new value of `a` is the value of `b`.
  void exactConversion(@LessThan({"#2", "#3"}) int i, double a, int b) {
    a = b;
  }

  // The declared type of the captured parameter `i` names the field `f`, which a method of an
  // anonymous class reassigns.
  void declaredCapturedByAnonymousClass(@IndexFor("f") int i, int[] c) {
    new Object() {
      void m() {
        // :: error: [reassignment.invalidates.type]
        f = c;
        f[i] = 0;
      }
    };
  }

  // The declared type of the captured parameter `i` names the field `f`, which a method of a local
  // class reassigns.
  void declaredCapturedByLocalClass(@IndexFor("f") int i, int[] c) {
    class Local {
      void m() {
        // :: error: [reassignment.invalidates.type]
        f = c;
        f[i] = 0;
      }
    }
  }

  // `i` is not effectively final, so the anonymous class cannot use it, and the reassignment of `f`
  // within the class cannot make its declared type false.
  void notEffectivelyFinalIsNotCaptured(@IndexFor("f") int i, int[] c) {
    i = i;
    new Object() {
      void m() {
        f = c;
      }
    };
  }

  // `i` is not effectively final, but the initializer of the anonymous class runs before the
  // enclosing method resumes, so the reassignment of `f` might make the declared type of `i` false.
  void anonymousClassInitializerReassignsField(@IndexFor("f") int i) {
    i = i;
    new Object() {
      {
        // :: error: [reassignment.invalidates.type]
        f = new int[0];
      }
    };
  }

  // The same, where the anonymous class is within a lambda expression.  The enclosing method can
  // use `i` after the lambda body runs.
  void anonymousClassInitializerInLambdaReassignsField(@IndexFor("this.f") int i) {
    i = i;
    Runnable r =
        () -> {
          new Object() {
            {
              // :: error: [reassignment.invalidates.type]
              f = new int[0];
            }
          };
        };
    r.run();
    f[i] = 0;
  }

  // `i` is not effectively final, so the anonymous class whose method contains the reassignment
  // cannot use it.  It does not matter that, within that method, the reassignment is in a lambda
  // expression and in an initializer of another anonymous class.
  void notEffectivelyFinalIsNotCapturedByNestedClass(@IndexFor("this.f") int i, int[] c) {
    i = i;
    new Object() {
      void m() {
        Runnable r =
            () -> {
              new Object() {
                {
                  f = c;
                }
              };
            };
      }
    };
  }

  // The local class assigns its own field `f`, not the field that the declared type of `i` names.
  void localClassFieldIsUnrelated(@IndexFor("this.f") int i, int[] c) {
    class Local {
      int[] f = new int[0];

      void m() {
        this.f = c;
      }
    }
  }

  static @org.checkerframework.checker.index.qual.PolyIndex int firstIndex(
      @org.checkerframework.checker.index.qual.PolyIndex int x, Object o) {
    return x;
  }

  @IndexFor("this.f") int fIndex;

  // Within its own initializer, `i` has a value after `i = this.fIndex`, and `this.f = c` might
  // make its declared type false.
  void reassignmentInOwnInitializer(int[] c) {
    // :: error: [reassignment.invalidates.type]
    @IndexFor("this.f") int i = firstIndex(i = this.fIndex, this.f = c);
  }

  // `i` has no value when the lambda expression is created, but it has one when the body runs.
  void lambdaCreatedBeforeLocalIsAssigned(int[] c) {
    @IndexFor("this.f") int i;
    Runnable r =
        () -> {
          // :: error: [reassignment.invalidates.type]
          this.f = c;
        };
    i = this.fIndex;
    r.run();
  }

  // The lambda expression is in the initializer of `i`, but its body might run after the
  // initializer completes.
  void lambdaInOwnInitializer(int[] c) {
    @IndexFor("this.f") int i =
        firstIndex(
            this.fIndex,
            (Runnable)
                () -> {
                  // :: error: [reassignment.invalidates.type]
                  this.f = c;
                });
  }

  // `i` is declared within the lambda body, so it has no value at the reassignment.
  void unassignedLocalDeclaredWithinLambda(int[] c) {
    Runnable r =
        () -> {
          @IndexFor("this.f") int i;
          this.f = c;
          i = this.fIndex;
        };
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
    // :: error: [reassignment.invalidates.type]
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
      // The Lower Bound Checker does not refine the type of `n++` where `n` is an `Integer`.
      // :: error: [array.length.negative]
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

  // `take()` is not side-effect-free, so the assignment might assign a different object's field
  // than the one it reads, and the declared type of `i`, which names the field `arr`, might not
  // hold afterward.
  void declaredSideEffectingReceiverIsNotSelfAssignment(@IndexFor("#2.arr") int i, Cursor c) {
    // :: error: [reassignment.invalidates.type]
    c.take().arr = c.take().arr;
  }

  // The two sides of the assignment differ in the source code, but `JavaExpression` represents both
  // as `SharedHolder.shared.arr`, discarding the qualifying expressions of the static field
  // `shared`.  The assignment assigns `left.arr` the value of `right.arr`, so the declared type of
  // `i`, which names `left.arr`, might not hold afterward.
  void declaredStaticFieldQualifierIsNotSelfAssignment(
      @IndexFor("#2.arr") int i, SharedHolder left, SharedHolder right) {
    // :: error: [reassignment.invalidates.type]
    ((SharedHolder.shared = left).shared).arr = ((SharedHolder.shared = right).shared).arr;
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

    // The assignment assigns the field of the current object the value of the field of the
    // enclosing object, so the declared type of `i`, which names `this.f`, might not hold
    // afterward.
    void declaredEnclosingObjectIsNotSelfAssignment(@IndexFor("this.f") int i) {
      // :: error: [reassignment.invalidates.type]
      this.f = Reassignment.this.f;
    }

    // A self-assignment of a field of the current object is not an error.
    void declaredThisFieldSelfAssignment(@IndexFor("this.f") int i) {
      this.f = this.f;
    }

    // The new value is the field `f` of the enclosing object, which `JavaExpression` prints as
    // "this.f".  Substituting it would require only that `i` is an index for the current object's
    // `f`, but the assignment makes `this.g` the enclosing object's `f`.
    void declaredAssignedFromEnclosingObject(@IndexFor({"this.g", "this.f"}) int i) {
      // :: error: [reassignment.invalidates.type]
      this.g = Reassignment.this.f;
    }

    // The assigned variable is the field `f` of the enclosing object, which `JavaExpression` prints
    // as "this.f".  The new value is the current object's `g`, but the declared type of `i` says
    // only that `i` is an index for the enclosing object's `g`.
    void declaredEnclosingObjectAssigned(
        @IndexFor({"Reassignment.this.f", "Reassignment.this.g"}) int i) {
      // :: error: [reassignment.invalidates.type]
      Reassignment.this.f = this.g;
    }

    // Both sides refer to the current object, and `i` is an index for the new value.
    void declaredCurrentObjectAssigned(@IndexFor({"this.f", "this.g"}) int i) {
      this.f = this.g;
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
  // Reassignments that must be accepted
  //

  // No declared type names `a`.
  void noDeclaredTypeNamesReassignedVariable(@IndexFor("#2") int i, int[] a, int[] b, int[] c) {
    b = c;
    a[i] = 0;
  }

  // A self-assignment does not change the value.
  void selfAssignment(@IndexFor("#2") int i, int[] a) {
    a = a;
    a[i] = 0;
  }

  // `b` has the same length as `a`, so `i` is still an index for `a` after `a = b`.
  void sameLenArray(@IndexFor("#2") int i, int[] a, int @SameLen("#2") [] b) {
    a = b;
    a[i] = 0;
  }

  // `b` and `c` have the same length as `a`, so `b` still has the same length as `a` after `a = c`.
  void sameLenOfSameLen(int[] a, int @SameLen("#1") [] b, int @SameLen("#1") [] c) {
    a = c;
    int @SameLen("a") [] x = b;
  }

  // `i` is less than the length of `c`, so `i` is still an index for `a` after `a = c`.
  void refinedForNewValue(@IndexFor("#2") int i, int[] a, int[] c) {
    if (i < c.length) {
      a = c;
      a[i] = 0;
    }
  }

  static class SuperFieldBase {
    int[] arr = new int[0];

    Holder h = new Holder();

    Holder hidden = new Holder();
  }

  static class SuperFieldSub extends SuperFieldBase {
    // This field hides `super.hidden`.
    Holder hidden = new Holder();

    // `super.h.arr` and `this.h.arr` are the same field.
    void superFieldChainRefinedForNewValue(@IndexFor("super.h.arr") int i, int[] c) {
      if (i < c.length) {
        this.h.arr = c;
      }
    }

    // `super.hidden` and `this.hidden` are different fields, but they might refer to the same
    // object.
    void hiddenFieldChain(@IndexFor("super.hidden.arr") int i, int[] c) {
      if (i < c.length) {
        // :: error: [reassignment.invalidates.type]
        this.hidden.arr = c;
      }
    }

    // `super.arr` and `this.arr` are the same field, and `i` is less than the length of `c`, so `i`
    // is still an index for `super.arr` after `this.arr = c`.
    void superFieldRefinedForNewValue(@IndexFor("super.arr") int i, int[] c) {
      if (i < c.length) {
        this.arr = c;
      }
    }
  }

  // No case declaration is in scope in the selector of a switch.
  void reassignmentInSwitchSelector(int[] a, int[] c, int n) {
    switch ((a = c).length) {
      case 0:
        @LTEqLengthOf("a") int i = a.length;
        break;
      default:
        break;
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

  // A pattern variable in a block that has ended is not in scope.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScope(Object o, int[] a, int[] c) {
    {
      if (o instanceof @IndexFor("a") Integer i) {
        a[i] = 0;
      }
    }
    a = c;
  }

  // A pattern variable is not in scope in the else branch.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeInElse(Object o, int[] a, int[] c) {
    if (o instanceof @IndexFor("a") Integer i) {
      a[i] = 0;
    } else {
      a = c;
    }
  }

  // A pattern variable is not in scope in the then branch if the pattern did not match.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeInNegatedThen(Object o, int[] a, int[] c) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      a = c;
    } else {
      a[i] = 0;
    }
  }

  // A pattern variable is not in scope in the right operand of `||` if the pattern did not match.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  boolean patternVariableNotInScopeAfterOr(Object o, int[] a, int[] c) {
    return o instanceof @IndexFor("a") Integer i || (a = c).length > 0;
  }

  // The then branch can complete normally, so the pattern variable is not in scope afterward.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterIf(Object o, int[] a, int[] c) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      System.out.println();
    }
    a = c;
  }

  // The same, where the then branch contains jumps but can complete normally.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterIfWithJumps(Object o, int[] a, int[] c, boolean b) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      if (b) {
        return;
      }
      while (true) {
        if (c.length == 0) {
          break;
        }
      }
    }
    a = c;
  }

  // The same, where the then branch ends with a `switch` statement that can complete normally.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterIfWithSwitch(Object o, int[] a, int[] c, int n) {
    if (!(o instanceof @IndexFor("a") Integer i)) {
      switch (n) {
        case 0 -> System.out.println();
        default -> throw new Error();
      }
    }
    a = c;
  }

  // The else branch can complete normally, so the pattern variable is not in scope afterward.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterIfElse(Object o, int[] a, int[] c) {
    if (o instanceof @IndexFor("a") Integer i) {
      a[i] = 0;
    } else {
      System.out.println();
    }
    a = c;
  }

  // The `break` exits the loop when the pattern does not match, so the pattern variable is not in
  // scope after the loop.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterWhileWithBreak(Object o, int[] a, int[] c) {
    while (!(o instanceof @IndexFor("a") Integer i)) {
      break;
    }
    a = c;
  }

  // The same, for a `do` loop.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterDoWithBreak(Object o, int[] a, int[] c, boolean b) {
    do {
      if (b) {
        break;
      }
    } while (!(o instanceof @IndexFor("a") Integer i));
    a = c;
  }

  // The same, for a `for` loop and a labeled `break` within a nested loop.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void patternVariableNotInScopeAfterForWithLabeledBreak(Object o, int[] a, int[] c, boolean b) {
    outer:
    for (; !(o instanceof @IndexFor("a") Integer i); ) {
      while (b) {
        break outer;
      }
    }
    a = c;
  }

  // A local or anonymous class cannot reassign a local variable of the enclosing method, so its
  // own variable of the same name is unrelated.
  void localOfAnonymousClassIsUnrelated(@IndexFor("#2") int i, int[] a, int[] c) {
    new Object() {
      void m() {
        int[] a = new int[0];
        a = c;
      }
    };
  }

  // `b` has the same length as `a`, so `i` is still a search index for `a` after `a = b`.
  void sameLenSearchIndex(@SearchIndexFor("#2") int i, int[] a, int @SameLen("#2") [] b) {
    a = b;
  }

  // `b` has the same length as `a`, so `i` is still a negative index for `a` after `a = b`.
  void sameLenNegativeIndex(@NegativeIndexFor("#2") int i, int[] a, int @SameLen("#2") [] b) {
    a = b;
  }

  // `b` has the same length as `a`, so `i` is still a substring index for `a` after `a = b`.
  void sameLenSubstringIndex(
      @SubstringIndexFor(value = "#2", offset = "-1") int i, String a, @SameLen("#2") String b) {
    a = b;
  }

  // `c` might not have the same length as `a`.  Both the Search Index Checker and the Upper Bound
  // Checker report the error.  The test harness treats two expected diagnostics that have the same
  // line and key as one, so each of these two tests suppresses the error of one checker, to require
  // the error of the other.
  @SuppressWarnings("upperbound:reassignment.invalidates.type") // test the Search Index Checker
  void notSameLenSearchIndex(@SearchIndexFor("#2") int i, int[] a, int[] c) {
    // :: error: [reassignment.invalidates.type]
    a = c;
  }

  @SuppressWarnings("searchindex:reassignment.invalidates.type") // test the Upper Bound Checker
  void notSameLenSearchIndexUpperBound(@SearchIndexFor("#2") int i, int[] a, int[] c) {
    // :: error: [reassignment.invalidates.type]
    a = c;
  }

  // The refinement `i < c.length` lets the Upper Bound Checker accept `a = c`, so only the Search
  // Index Checker reports the error.
  void notSameLenSearchIndexOnly(@SearchIndexFor("#2") int i, int[] a, int[] c) {
    if (i < c.length) {
      // :: error: [reassignment.invalidates.type]
      a = c;
    }
  }

  // `b` has the length of `c`, which has the length of `a`, so `d` still has the same length as
  // `a` after `a = b`.
  void sameLenChain(
      int[] a, int @SameLen("#1") [] c, int @SameLen("#2") [] b, int @SameLen("#1") [] d) {
    a = b;
  }

  // The declared type of `a`, rather than that of `b`, states that they have the same length.
  void sameLenDeclaredOnReassignedArray(@IndexFor("#2") int i, int @SameLen("#3") [] a, int[] b) {
    a = b;
  }

  // The declared component type of `rows` states that `rows[0]` has the same length as `c`, which
  // has the same length as `a`.
  void sameLenArrayElement(
      @IndexFor("#2") int i,
      int[] a,
      int @SameLen("#2") [] c,
      int @MinLen(1) [] @SameLen("#3") [] rows) {
    a = rows[0];
  }

  // The refined type of `i` is a literal, but its declared type is still an index for `a`.
  void sameLenLiteralRefinement(int @MinLen(1) [] a, int @MinLen(1) @SameLen("#1") [] b) {
    @IndexFor("a") int i = 0;
    a = b;
  }

  // The bound of `i` for `a` is stronger than required, and `b` has the same length as `a`.
  void sameLenStrongerOffset(int[] a, int @SameLen("#1") [] b, @LTOMLengthOf("#1") int j) {
    @LTLengthOf("a") int i = j;
    a = b;
  }

  // After `a = b`, `i + x < b.length` follows from the bound for `a`, and `i + y < b.length` is
  // already a bound for `b`.
  void sameLenDifferentOffsets(
      int[] a,
      int @SameLen("#1") [] b,
      @LTLengthOf(
              value = {"#1", "#2"},
              offset = {"#4", "#5"})
          int i,
      int x,
      int y) {
    a = b;
  }

  // After `a = b`, `i + b.length < s.length` follows from `i + a.length < s.length`, because `b`
  // has the same length as `a`.
  void sameLenLengthInOffset(
      int[] a,
      int @SameLen("#1") [] b,
      int[] s,
      @LTLengthOf(value = "#3", offset = "#1.length") int i) {
    a = b;
  }

  // `c` might be longer than `a`, so `i + c.length` might not be less than `s.length`.
  void notSameLenLengthInOffset(
      int[] a, int[] c, int[] s, @LTLengthOf(value = "#3", offset = "#1.length") int i) {
    // :: error: [reassignment.invalidates.type]
    a = c;
  }

  // `c` has the same length as `a`, so the refined bound of `i` for `a` becomes a bound for `c`,
  // and `i` is still an index for `a` after `a = c`.
  void sameLenRefinedLocal(int[] a, int @SameLen("#1") [] c) {
    int i = a.length - 1;
    if (i < 0) {
      return;
    }
    a = c;
    a[i] = 0;
  }

  // An offset that names `a` describes the old array, so it is not kept for `c`.
  void sameLenRefinedOffsetNamesTarget(int[] a, int @SameLen("#1") [] c, int[] s) {
    if (s.length > a.length) {
      int i = s.length - a.length - 1;
      if (i < 0) {
        return;
      }
      a = c;
      // :: error: [assignment]
      @LTLengthOf(value = "s", offset = "a.length") int j = i;
    }
  }

  static class SameLenFieldHolder {
    int[] ref;
    int @SameLen("this.ref") [] items;

    // `this.items` has the same length as `this.ref`, and so does `b`.
    void thisReceiver(
        int[] a, @IndexFor({"this.items", "#1"}) int i, int @SameLen("this.ref") [] b) {
      a = b;
    }

    // `other.items` has the same length as `other.ref`, which need not be the length of
    // `this.ref`.
    void otherReceiver(
        SameLenFieldHolder other,
        int[] a,
        @IndexFor({"#1.items", "#2"}) int i,
        int @SameLen("this.ref") [] b) {
      // :: error: [reassignment.invalidates.type]
      a = b;
    }
  }

  // The offset `b.length()` is equal to the offset `a.length()`.
  void sameLenInOffset(
      String s,
      String a,
      @SameLen("#2") String b,
      @LTLengthOf(value = "#1", offset = "#2.length()") int i) {
    a = b;
  }

  // The offset `c.length()` might not be equal to the offset `a.length()`.
  void notSameLenInOffset(
      String s, String a, String c, @LTLengthOf(value = "#1", offset = "#2.length()") int i) {
    // :: error: [reassignment.invalidates.type]
    a = c;
  }

  // The offset `s.length()` is equal to the offset `a.length`, though `s` is a string and `a` is an
  // array.
  void sameLenArrayAndStringInOffset(
      int n,
      int[] a,
      @SameLen("#2") String s,
      int[] seq,
      @LTLengthOf(
              value = {"#4", "#4"},
              offset = {"#1", "#2.length"})
          int i) {
    n = s.length();
  }

  // `a.length + b.length` is equal to `rows[0].length + rows[1].length`, but the terms can be
  // paired only by pairing `b` with `rows[0]` and `a` with `rows[1]`.
  void sameLenOffsetPairing(
      int n,
      int[][] rows,
      int @SameLen({"#2[0]", "#2[1]"}) [] a,
      int @SameLen("#2[0]") [] b,
      int[] seq,
      @LTLengthOf(
              value = {"#5", "#5"},
              offset = {"#1 + #4.length", "#2[0].length + #2[1].length"})
          int i) {
    n = a.length;
  }

  // Like `sameLenOffsetPairing`, but `rows[0]` and `rows[1]` are in the other order.
  void sameLenOffsetPairingOtherOrder(
      int n,
      int[][] rows,
      int @SameLen({"#2[1]", "#2[0]"}) [] a,
      int @SameLen("#2[0]") [] b,
      int[] seq,
      @LTLengthOf(
              value = {"#5", "#5"},
              offset = {"#1 + #4.length", "#2[1].length + #2[0].length"})
          int i) {
    n = a.length;
  }

  // `b.length + a.length` is equal to `a.length + rows[1].length`, but the terms can be paired only
  // by pairing `b` with `a` and `a` with `rows[1]`, not by pairing `a` with itself.
  void sameLenOffsetPairingCommonTerm(
      int n,
      int[][] rows,
      int @SameLen({"#2[0]", "#2[1]"}) [] a,
      int @SameLen("#2[0]") [] b,
      int[] seq,
      @LTLengthOf(
              value = {"#5", "#5"},
              offset = {"#1 + #3.length", "#3.length + #2[1].length"})
          int i) {
    n = b.length;
  }

  static class SizedCollection {
    // This field is unrelated to the size of the collection.
    int length;

    int size;

    @SuppressWarnings("index") // this method defines the length
    @org.checkerframework.dataflow.qual.Pure
    @LengthOf("this") int size() {
      return size;
    }
  }

  // `a` and `b` have the same size, but their fields `length` might differ.
  void notSameLenLengthField(
      int n,
      SizedCollection a,
      @SameLen("#2") SizedCollection b,
      int[] seq,
      @LTLengthOf(
              value = {"#4", "#4"},
              offset = {"#1", "#2.length"})
          int i) {
    // :: error: [reassignment.invalidates.type]
    n = b.length;
  }

  // `a.size()` and `b.size()` are lengths of sequences that have the same length.
  void sameLenSizeInOffset(
      int n,
      SizedCollection a,
      @SameLen("#2") SizedCollection b,
      int[] seq,
      @LTLengthOf(
              value = {"#4", "#4"},
              offset = {"#1", "#2.size()"})
          int i) {
    n = b.size();
  }

  // `b` has the same length as `c`, but the offset `x + y + y` for `c` does not imply the offset
  // `x + x + y` for `b`.
  void notSameLenRepeatedTermInOffset(
      int x,
      int y,
      int[] a,
      int @SameLen("#5") [] b,
      int[] c,
      @LTLengthOf(
              value = {"#3", "#5"},
              offset = {"#1 + #1 + #2", "#1 + #2 + #2"})
          int i) {
    // :: error: [reassignment.invalidates.type]
    a = b;
  }

  // The refined type of `i` is a bound for `d`, which has the same length as `c`.  Only the
  // declared type of `i` is a bound for `b`.
  void sameLenRefinedAndDeclared(
      int @MinLen(2) [] a,
      int @MinLen(2) [] b,
      int @MinLen(2) [] c,
      int @SameLen("#3") [] d,
      @LTLengthOf("#4") @IntRange(from = 0, to = 1) int j) {
    @LTLengthOf({"a", "b"}) int i = j;
    a = c;
  }

  // The new array has the same length as `b`.
  void sameLenArrayCreation(int[] a, int[] b, @LTLengthOf({"#1", "#2"}) int i) {
    a = new int[b.length];
  }

  // The new array has the same length as `b`, which might not have the same length as `a`.
  void notSameLenArrayCreation(int[] a, int[] b, @LTLengthOf("#1") int i) {
    // :: error: [reassignment.invalidates.type]
    a = new int[b.length];
  }

  static class SameLenFields {
    int[] ref;
    int @SameLen("this.ref") [] items;

    // `a` has the same length as `this.ref`, but `other.items` has the same length as `other.ref`.
    void sameLenOfOtherObject(int[] a, SameLenFields other, @LTLengthOf("#1") int i) {
      if (a == this.ref) {
        // :: error: [reassignment.invalidates.type]
        a = other.items;
      }
    }

    // `this.items` has not been assigned, so its declared type might not hold.
    SameLenFields(int[] a, @LTLengthOf("#1") int i) {
      if (a == this.ref) {
        // :: error: [reassignment.invalidates.type]
        a = this.items;
      }
    }
  }

  static class SameLenHidingFields extends SameLenFields {
    // This field hides the inherited field `ref`, which the declared type of `items` names.
    int[] ref;
    int @SameLen("this.ref") [] k;

    SameLenHidingFields(int[] a) {
      super(a, -1);
    }

    // `b` has the length of `SameLenHidingFields.ref`, but `items` has the length of
    // `SameLenFields.ref`.
    void inheritedFieldInBound(
        int[] a, @LTLengthOf({"this.items", "#1"}) int i, int @SameLen("this.ref") [] b) {
      // :: error: [reassignment.invalidates.type]
      a = b;
    }

    // `k` and `b` both have the length of `SameLenHidingFields.ref`.
    void ownFieldInBound(
        int[] a, @LTLengthOf({"this.k", "#1"}) int i, int @SameLen("this.ref") [] b) {
      a = b;
    }

    // `a` has the length of `SameLenHidingFields.ref`, but `items` has the length of
    // `SameLenFields.ref`.
    void inheritedFieldAssigned(int[] a, @LTLengthOf("#1") int i) {
      if (a == this.k) {
        // :: error: [reassignment.invalidates.type]
        a = this.items;
      }
    }

    // Like `inheritedFieldAssigned`, but the value is a copy of `items`.
    void inheritedFieldCopied(int[] a, @LTLengthOf("#1") int i) {
      int[] t = this.items;
      if (a == this.k) {
        // :: error: [reassignment.invalidates.type]
        a = t;
      }
    }

    // The same, where the copied value is a conditional expression.
    void inheritedFieldCopiedConditionally(int[] a, @LTLengthOf("#1") int i, boolean flag) {
      int[] t = flag ? this.items : (items);
      if (a == this.k) {
        // :: error: [reassignment.invalidates.type]
        a = t;
      }
    }

    // `a` has the length of `SameLenFields.ref`, but `k` has the length of
    // `SameLenHidingFields.ref`.
    void inheritedFieldCompared(int[] a, @LTLengthOf("#1") int i) {
      if (a == this.items) {
        // :: error: [reassignment.invalidates.type]
        a = this.k;
      }
    }

    // The new array has the length of `SameLenFields.ref`.
    void inheritedFieldLengthInArrayCreation(int[] a, @LTLengthOf("#1") int i) {
      if (a == this.k) {
        // :: error: [reassignment.invalidates.type]
        a = new int[this.items.length];
      }
    }

    // The same, where the new array is copied.
    void inheritedFieldLengthInArrayCreationCopied(int[] a, @LTLengthOf("#1") int i) {
      int[] t = new int[this.items.length];
      if (a == this.k) {
        // :: error: [reassignment.invalidates.type]
        a = t;
      }
    }

    // `t` and `a` both have the length of `SameLenHidingFields.ref`.
    void ownFieldCopied(int[] a, @LTLengthOf("#1") int i) {
      int[] t = this.k;
      if (a.length == this.ref.length) {
        a = t;
      }
    }
  }

  static class SameLenSuperField extends SameLenFields {
    int @SameLen("super.ref") [] own;

    SameLenSuperField(int[] a) {
      super(a, -1);
    }

    // `this.own` and `b` both have the length of `super.ref`.
    void superFieldOfThis(
        int[] a, @LTLengthOf({"this.own", "#1"}) int i, int @SameLen("super.ref") [] b) {
      a = b;
    }

    // `other.own` has the length of the field `ref` of `other`, but `b` has the length of the field
    // `ref` of `this`.
    void superFieldOfOther(
        SameLenSuperField other,
        int[] a,
        @LTLengthOf({"#1.own", "#2"}) int i,
        int @SameLen("super.ref") [] b) {
      // :: error: [reassignment.invalidates.type]
      a = b;
    }

    // The same, where the value is a copy of `other.own`.
    void superFieldOfOtherCopied(SameLenSuperField other, int[] a, @LTLengthOf("#2") int i) {
      int[] t = other.own;
      if (a == this.own) {
        // :: error: [reassignment.invalidates.type]
        a = t;
      }
    }
  }

  class SameLenInner {
    // This field has the same name as a field of the enclosing class.
    int[] f;
    int @SameLen("Reassignment.this.f") [] items;

    // `other.items` has the length of the enclosing object's `f`, but `b` has the length of
    // `other.f`.
    void enclosingInstanceInDeclaredType(
        SameLenInner other,
        int[] a,
        int @SameLen("#1.f") [] b,
        @LTLengthOf({"#1.items", "#2"}) int i) {
      // :: error: [reassignment.invalidates.type]
      a = b;
    }

    // The same, where the value is a copy of `other.items`.
    void enclosingInstanceInDeclaredTypeCopied(
        SameLenInner other, int[] a, @LTLengthOf("#2") int i) {
      int[] t = other.items;
      if (a == other.f) {
        // :: error: [reassignment.invalidates.type]
        a = t;
      }
    }

    // `Reassignment.this.f`, rather than `this.f`, has the old length of the assigned variable.
    void enclosingFieldTarget(int[] b, int i) {
      if (this.f.length == b.length && i >= 0 && i < Reassignment.this.f.length) {
        Reassignment.this.f = b;
        // :: error: [array.access.unsafe.high.range]
        b[i] = 0;
      }
    }

    // `this.f`, rather than `Reassignment.this.f`, has the same length as `b`.
    void enclosingFieldValue(int[] b, int i) {
      if (this.f.length == b.length && i >= 0 && i < b.length) {
        b = Reassignment.this.f;
        // :: error: [array.access.unsafe.high.range]
        b[i] = 0;
      }
    }

    // `this.f` has the same length as `b`.
    void currentFieldTarget(int[] b, int i) {
      if (this.f.length == b.length && i >= 0 && i < this.f.length) {
        this.f = b;
        this.f[i] = 0;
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
    void arrayLengthIsNotField(int[] a, @LessThan("#1.length") int i) {
      length = 3;
    }

    // The `length` of an array is not the field `length`.
    void arrayLengthRefinementSurvives(int[] a, int i) {
      if (i < a.length) {
        length = 3;
        @LessThan("a.length") int j = i;
      }
    }

    // `other` might be `this`.
    void sameFieldOfOtherReceiver(HasLengthField other, @LessThan("#1.length") int i) {
      // :: error: [reassignment.invalidates.type]
      length = 3;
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

  @org.checkerframework.dataflow.qual.TerminatesExecution
  static void halt() {
    throw new Error();
  }

  // A reassignment in unreachable code is not checked.
  void unreachableReassignment(@IndexFor("#2") int i, int[] a, int[] c) {
    halt();
    a = c;
  }

  // `i` has no value at `a = c`.  An assignment to `i` is checked against the new array.
  void unassignedLocal(int[] a, int[] c) {
    @IndexFor("a") int i;
    a = c;
  }

  // In the second iteration, `i` has the value that the first iteration assigned.
  void unassignedLocalAssignedInLoop(int[] a, int[] c, boolean b) {
    @IndexFor("a") int i;
    while (b) {
      // :: error: [reassignment.invalidates.type]
      a = c;
      // :: error: [assignment]
      i = a.length - 1;
    }
  }

  // `i`, which a `for` loop declares, never has a value.
  void unassignedLocalOfForLoop(int[] a, int[] c, boolean b) {
    for (@LTEqLengthOf("a") int i; b; ) {
      a = c;
      break;
    }
  }

  // In the second iteration, `i` has the value that the first iteration assigned.
  void unassignedLocalOfForLoopAssignedInBody(int[] a, int[] c, boolean b) {
    for (@LTEqLengthOf("a") int i; b; ) {
      // :: error: [reassignment.invalidates.type]
      a = c;
      i = a.length;
    }
  }

  // The right-hand side of the first assignment to `i` reassigns `a`, before `i` has a value.
  void reassignmentWithinFirstAssignment(int[] a, int[] c) {
    @LTEqLengthOf("a") int i;
    i = (a = c) == c ? 0 : 0;
  }

  // The same, but in the second iteration, `i` has the value that the first iteration assigned.
  void reassignmentWithinAssignmentInLoop(int[] a, int[] c, boolean b) {
    @LTEqLengthOf("a") int i;
    while (b) {
      // :: error: [reassignment.invalidates.type]
      i = (a = c) == c ? 0 : 0;
    }
  }

  // The declared type of the pattern variable `i` names the field `f`.
  @SuppressWarnings("instanceof.pattern.unsafe") // the test does not verify the binding
  void declaredPatternVariableNamesField(Object o, int[] c) {
    if (o instanceof @IndexFor("f") Integer i) {
      // :: error: [reassignment.invalidates.type]
      f = c;
    }
  }

  // The declared type of `a` names `a`.  The new array's element is an index for the old array,
  // but not necessarily for the new one.
  void declaredTypeNamesItself(int @MinLen(1) [] b) {
    @SuppressWarnings("index") // the test does not verify the initial value
    @IndexFor("a") int[] a = b;
    // :: error: [reassignment.invalidates.type]
    a = new @IndexFor("a") int[] {a[0]};
  }

  // The same, where the new array is one of the possible values of a conditional expression.  The
  // other one, `a` itself, does not change the value of `a`.
  void declaredTypeNamesItselfConditional(int @MinLen(1) [] b, boolean flag) {
    @SuppressWarnings("index") // the test does not verify the initial value
    @IndexFor("a") int[] a = b;
    // :: error: [reassignment.invalidates.type]
    a = flag ? new @IndexFor("a") int[] {a[0]} : a;
  }

  @org.checkerframework.dataflow.qual.Pure
  @org.checkerframework.dataflow.qual.TerminatesExecution
  static @IndexFor("#1") int abort(int[] a) {
    throw new Error();
  }

  // The new array is never created, because `abort` does not return.
  void declaredTypeNamesItselfUnreachable(int @MinLen(1) [] b, boolean flag) {
    @SuppressWarnings("index") // the test does not verify the initial value
    @IndexFor("a") int[] a = b;
    a = flag ? a : new @IndexFor("a") int[] {abort(a)};
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] find(Object key) {
    return f;
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] find(String key) {
    return g;
  }

  // `x` and `s` have different static types, so replacing `x` by `s` in `find(x)` would call a
  // different overload of `find`.
  void declaredOverloadDependsOnStaticType(
      Object x, String s, @IndexFor({"find(#1)", "find(#2)"}) int i) {
    // :: error: [reassignment.invalidates.type]
    x = s;
  }

  static class GenericBox<T> {
    T item;
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] find(Number key) {
    return f;
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] find(Integer key) {
    return g;
  }

  // `x` and `y` have the same erasure but different type arguments, so replacing `x` by `y` in
  // `find(x.item)` would call a different overload of `find`.
  void declaredOverloadDependsOnTypeArgumentOfReceiver(
      GenericBox<? extends Number> x,
      GenericBox<Integer> y,
      @IndexFor({"find(#1.item)", "find(#2.item)"}) int i) {
    // :: error: [reassignment.invalidates.type]
    x = y;
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] findList(Object key) {
    return f;
  }

  @org.checkerframework.dataflow.qual.Pure
  int[] findList(List<Integer> key) {
    return g;
  }

  // `x` and `y` have the same erased type, but their type arguments differ, so replacing `x` by `y`
  // in `findList(x)` would call a different overload of `findList`.
  void declaredOverloadDependsOnTypeArgument(
      List<? extends Number> x,
      List<Integer> y,
      @IndexFor({"findList(#1)", "findList(#2)"}) int i) {
    // :: error: [reassignment.invalidates.type]
    x = y;
  }

  // The assignment rounds the value of `b`, so `i < b` does not imply `i < a` afterward.
  void declaredRoundingConversion(@LessThan({"#2", "#3"}) int i, float a, long b) {
    // :: error: [reassignment.invalidates.type]
    a = b;
  }

  // The conversion from int to long preserves the value.
  void declaredExactConversion(@LessThan({"#2", "#3"}) int i, long a, int b) {
    a = b;
  }

  // The local variable `java` is not the package `java` in the qualified name `java.io.File`.
  void declaredLocalNamedLikePackage(@LTLengthOf("java.io.File.separator") int i) {
    int java = 0;
    java = 1;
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
}
