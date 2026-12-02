import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.common.value.qual.IntVal;

// A != between two boxed values compares object identity, not numeric values.
public class BoxedNotEqual {

  void boxedNotEqualZero(@NonNegative Integer n, @IntVal(0) Integer zero) {
    if (n != zero) {
      // Distinct Integer objects can both hold 0.
      // :: error: [assignment]
      @Positive Integer p = n;
    }
  }

  void boxedEqualZero(@NonNegative Integer n, @IntVal(0) Integer zero) {
    if (n == zero) {
    } else {
      // :: error: [assignment]
      @Positive Integer p = n;
    }
  }

  void boxedNotEqualNegativeOne(@GTENegativeOne Integer n, @IntVal(-1) Integer negOne) {
    if (n != negOne) {
      // :: error: [assignment]
      @NonNegative Integer p = n;
    }
  }

  void boxedCastNotEqualZero(@NonNegative Integer n, @IntVal(0) Integer zero) {
    if ((Integer) n != zero) {
      // :: error: [assignment]
      @Positive Integer p = n;
    }
  }

  void primitiveNotEqualZero(@NonNegative int n) {
    if (n != 0) {
      @Positive int p = n;
    }
  }

  // If one operand is primitive, then the comparison unboxes the other operand and compares
  // numeric values.

  void mixedNotEqualZero(@NonNegative Integer n) {
    if (n != 0) {
      @Positive Integer p = n;
    }
  }

  void mixedEqualZero(@NonNegative Integer n) {
    if (0 == n) {
    } else {
      @Positive Integer p = n;
    }
  }

  void mixedNotEqualNegativeOne(@GTENegativeOne Integer n) {
    if (n != -1) {
      @NonNegative Integer p = n;
    }
  }

  // The comparison widens the unboxed operand.

  void widenedShortNotEqualZero(@NonNegative Short s) {
    if (s != 0) {
      @Positive Short p = s;
    }
  }

  void widenedIntegerNotEqualLongZero(@NonNegative Integer n) {
    if (n != 0L) {
      @Positive Integer p = n;
    }
  }
}
