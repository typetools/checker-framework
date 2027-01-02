import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.dataflow.qual.Pure;

// A case constant or a numeric comparison refines a value whose type is a primitive wrapper class,
// such as Integer.  The CFG unboxes such a value before comparing it.
public class BoxedComparison {

  void boxed(Integer i) {
    switch (i) {
      case 1:
        @IntVal(1) Integer one = i;
        break;
      case 2:
      case 3:
        @IntVal({2, 3}) Integer twoOrThree = i;
        // :: error: [assignment]
        @IntVal(2) Integer two = i;
        break;
      default:
        break;
    }
  }

  void boxedLocal(int x) {
    Integer i = x;
    switch (i) {
      case 1:
        @IntVal(1) Integer one = i;
        @IntVal(1) int oneUnboxed = i;
        break;
      default:
        break;
    }
  }

  void equalTo(Integer i) {
    if (i == 1) {
      @IntVal(1) Integer one = i;
    }
    if (1 != i) {
    } else {
      @IntVal(1) Integer one = i;
    }
  }

  void equalToWidened(Integer i, Short s) {
    if (i == 1L) {
      @IntVal(1) Integer one = i;
    }
    if (s == 2L) {
      @IntVal(2) Short two = s;
    }
  }

  void lessThanWidened(@IntRange(from = 0, to = 10) Integer i) {
    if (i < 5L) {
      @IntRange(from = 0, to = 4) Integer small = i;
    } else {
      @IntRange(from = 5, to = 10) Integer large = i;
    }
  }

  // A loop condition that compares to a literal replaces the value of the unboxed operand, and
  // refines the boxed value too.
  void loopBound(Integer i) {
    while (i < 5) {
      @IntRange(to = 4) Integer small = i;
      i = i + 1;
    }
  }

  void lessThan(@IntRange(from = 0, to = 10) Integer i) {
    if (i < 5) {
      @IntRange(from = 0, to = 4) Integer small = i;
    } else {
      @IntRange(from = 5, to = 10) Integer large = i;
    }
  }

  // The left operand unboxes the value of `i` before the right operand reassigns `i`, so the
  // comparison does not refine the new value of `i`.
  void reassignedInRightOperand() {
    Integer i = 1;
    if (i == (i = 2) - 1) {
      @IntVal(2) Integer two = i;
      // :: error: [assignment]
      @IntVal(1) Integer one = i;
    }
  }

  // `+ 0` makes the comparison numeric rather than a reference comparison of two Integers.
  void incrementedInRightOperand() {
    Integer i = 1;
    if (i == i++ + 0) {
      // :: error: [assignment]
      @IntVal(1) Integer one = i;
    }
  }

  // The right operand assigns a different variable, so the comparison refines `i`.
  void otherVariableAssignedInRightOperand(Integer i, int j) {
    if (i == (j = 1)) {
      @IntVal(1) Integer one = i;
    }
  }

  Integer field;

  int setFieldToTwo() {
    field = 2;
    return 1;
  }

  // A method call in the right operand might write a field.
  void fieldWithCallInRightOperand() {
    field = 1;
    if (field == setFieldToTwo()) {
      // :: error: [assignment]
      @IntVal(1) Integer one = field;
    }
  }

  static Integer staticField;

  static final int CONSTANT_ONE = 1;

  static class Lazy {
    static @IntVal(1) int one = 1;

    static {
      staticField = 2;
    }
  }

  // Reading `Lazy.one` might initialize class `Lazy`, whose initializer writes `staticField`.
  void staticFieldReadInRightOperand(Integer input, Integer i) {
    staticField = input;
    if (staticField == Lazy.one) {
      // :: error: [assignment]
      @IntVal(1) Integer one = staticField;
    }
    // Class initialization cannot write a local variable.
    if (i == Lazy.one) {
      @IntVal(1) Integer one = i;
    }
  }

  // Reading a constant variable does not initialize its class.
  void constantReadInRightOperand(Integer input) {
    staticField = input;
    if (staticField == CONSTANT_ONE) {
      @IntVal(1) Integer one = staticField;
    }
  }

  static class Holder {
    Integer f;
    Integer g;
  }

  // The assignment writes field `f` of the original value of `p`, so the comparison does not refine
  // `p.f`, which is now field `f` of `q`.
  void assignmentToFieldOfReassignedReceiver(Holder p, Holder q) {
    q.f = 2;
    if ((p.f = (p = q).g) == 1) {
      // :: error: [assignment]
      @IntVal(1) Integer one = p.f;
    }
  }

  // A comparison of a nested assignment refines each local variable target and the right-hand side.
  void nestedAssignmentOfLocals(Integer i, Integer j, Integer other) {
    if ((i = (j = other)) == 1) {
      @IntVal(1) Integer oneI = i;
      @IntVal(1) Integer oneJ = j;
      @IntVal(1) Integer oneOther = other;
    }
  }

  // The assignment changes what the right-hand side `a[i]` denotes.
  void assignmentWithRightHandSideThatContainsTarget(Integer i, Integer[] a) {
    if ((i = a[i]) == 1) {
      @IntVal(1) Integer one = i;
      // :: error: [assignment]
      @IntVal(1) Integer element = a[i];
    }
  }

  // The assignment to `staticField` might initialize its class, whose initializer might write
  // `this.field`.
  void nestedAssignmentAfterStaticField(Integer other) {
    if ((staticField = (this.field = other)) == 1) {
      @IntVal(1) Integer one = staticField;
      // :: error: [assignment]
      @IntVal(1) Integer notOne = this.field;
    }
  }

  static class Indexed {
    static final int ZERO = 0;
    int n;
  }

  // Evaluating the operand changes what it denotes:  it reads `h.n` before it assigns `h`.
  void operandThatWritesItsOwnPart(Integer[] a, Indexed h, Indexed q) {
    if (a[h.n + (h = q).ZERO] == 1) {
      // :: error: [assignment]
      @IntVal(1) Integer one = a[h.n + Indexed.ZERO];
    }
  }

  void loopOperandThatWritesItsOwnPart(Integer[] a, Indexed h, Indexed q) {
    while (a[h.n + (h = q).ZERO] < 5) {
      // :: error: [assignment]
      @IntRange(to = 4) Integer small = a[h.n + Indexed.ZERO];
    }
  }

  void selectorThatWritesItsOwnPart(Integer[] a, Indexed h, Indexed q) {
    switch (a[h.n + (h = q).ZERO]) {
      case 1:
        // :: error: [assignment]
        @IntVal(1) Integer one = a[h.n + Indexed.ZERO];
        break;
      default:
        break;
    }
  }

  void rightHandSideThatWritesItsOwnPart(Integer i, Integer[] a, Indexed h, Indexed q) {
    if ((i = a[h.n + (h = q).ZERO]) == 1) {
      @IntVal(1) Integer one = i;
      // :: error: [assignment]
      @IntVal(1) Integer element = a[h.n + Indexed.ZERO];
    }
  }

  // Evaluating these operands writes nothing, so the comparison refines them.
  void stableOperands(Integer[] a, int k, Indexed h) {
    if (a[k] == 1) {
      @IntVal(1) Integer one = a[k];
    }
    if (a[h.n + Indexed.ZERO] == 1) {
      @IntVal(1) Integer one = a[h.n + Indexed.ZERO];
    }
    while (a[k] < 5) {
      @IntRange(to = 4) Integer small = a[k];
    }
  }

  static Integer[] staticArray = {1, 2};

  @Pure
  Integer pureMethod() {
    return 1;
  }

  void stableStaticFieldAndMethodCall(int k) {
    if (staticArray[k] == 1) {
      @IntVal(1) Integer one = staticArray[k];
    }
    if (pureMethod() == 1) {
      @IntVal(1) Integer one = pureMethod();
    }
  }
}
