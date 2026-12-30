import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// For integers, `x < n + 1` implies `x <= n`.  That is not true if `x` is a floating-point value.
class LessThanFloatNotEqual {

  // If `n` is 0 and `x` is 0.5, then every condition is true.
  void doublePlusOne(@NonNegative int n, @NonNegative int zero, double x) {
    if (x >= zero && x < n + 1 && x != n) {
      // :: error: [assignment]
      @Positive int y = n;
    }
  }

  void doubleEquivalentToPlusOne(@NonNegative int n, @NonNegative int zero, double x) {
    if (x >= zero && x < n + 2 - 1 && x != n) {
      // :: error: [assignment]
      @Positive int y = n;
    }
  }

  void floatOnRight(@NonNegative int n, @NonNegative int zero, float x) {
    if (x >= zero && x < n + 2 - 1 && n != x) {
      // :: error: [assignment]
      @Positive int y = n;
    }
  }

  void boxed(@NonNegative int n, @NonNegative int zero, Double x) {
    if (x >= zero && x < n + 2 - 1 && x != n) {
      // :: error: [assignment]
      @Positive int y = n;
    }
  }

  <T extends Double> void typeVariable(@NonNegative int n, @NonNegative int zero, T x) {
    if (x >= zero && x < n + 2 - 1 && x != n) {
      // :: error: [assignment]
      @Positive int y = n;
    }
  }

  void integral(@NonNegative int n, @NonNegative int x) {
    if (x < n + 1 && x != n) {
      @Positive int y = n;
    }
    if (x < n + 2 - 1 && x != n) {
      @Positive int y = n;
    }
  }

  void integralWidened(@NonNegative long n, @NonNegative int x) {
    if (x < n + 2 - 1 && x != n) {
      @Positive long y = n;
    }
  }
}
