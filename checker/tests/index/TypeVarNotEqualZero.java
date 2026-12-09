import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A comparison with a primitive unboxes an operand whose type is a type variable with a boxed
// bound, and it refines that operand as it refines a boxed operand.
//
// TODO: Each annotation.intrange.on.noninteger error is a false positive of the Value Checker.
// Pull request #8390 eliminates it, so once #8390 contains this test, remove each expected error.
public class TypeVarNotEqualZero {

  <T extends Integer> void notEqualZero(@NonNegative T t) {
    if (t != 0) {
      // :: error: [annotation.intrange.on.noninteger]
      @Positive T p = t;
    }
  }

  <T extends Integer> void equalZero(@NonNegative T t) {
    if (0 == t) {
    } else {
      // :: error: [annotation.intrange.on.noninteger]
      @Positive T p = t;
    }
  }

  <T extends Integer> void notEqualNegativeOne(@GTENegativeOne T t) {
    if (t != -1) {
      // :: error: [annotation.intrange.on.noninteger]
      @NonNegative T p = t;
    }
  }

  <T extends Short> void widenedNotEqualZero(@NonNegative T t) {
    if (t != 0) {
      // :: error: [annotation.intrange.on.noninteger]
      @Positive T p = t;
    }
  }
}
