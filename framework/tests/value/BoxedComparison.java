import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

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
}
