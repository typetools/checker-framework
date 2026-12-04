import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A comparison with a primitive unboxes an operand whose type is a type variable with a boxed
// bound, and it refines that operand as it refines a boxed operand.
public class TypeVarNotEqualZero {

  <T extends Integer> void notEqualZero(@NonNegative T t) {
    if (t != 0) {
      @Positive Integer p = t;
    }
  }

  <T extends Integer> void equalZero(@NonNegative T t) {
    if (0 == t) {
    } else {
      @Positive Integer p = t;
    }
  }

  <T extends Integer> void notEqualNegativeOne(@GTENegativeOne T t) {
    if (t != -1) {
      @NonNegative Integer p = t;
    }
  }

  <T extends Short> void widenedNotEqualZero(@NonNegative T t) {
    if (t != 0) {
      @Positive Short p = t;
    }
  }
}
