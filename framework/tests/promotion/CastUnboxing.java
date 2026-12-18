// A cast of a boxed primitive to a primitive type unboxes it (JLS 5.5).  The Promotion Checker's
// getUnboxedType gives the unboxed value @Promoted, so the cast's type is @Promoted, and the cast
// is safe.

import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;
import org.checkerframework.framework.testchecker.promotion.qual.Promoted;

public class CastUnboxing {

  void same(@NotPromoted Integer x) {
    @Promoted int n = (int) x;
    // :: error: [assignment]
    @NotPromoted int m = (int) x;
  }

  void widened(@NotPromoted Integer x) {
    @Promoted long n = (long) x;
  }

  // Casting conversion does not permit unboxing followed by narrowing, so unbox to int first.
  void narrowed(@NotPromoted Integer x) {
    @Promoted short n = (short) (int) x;
    // :: error: [assignment]
    @NotPromoted short m = (short) (int) x;
  }

  <T extends @NotPromoted Integer> void typeVariable(T x) {
    @Promoted int n = (int) x;
    // :: error: [assignment]
    @NotPromoted int m = (int) x;
  }

  // A cast that does not unbox does not change the qualifier.
  void noUnboxing(@NotPromoted int i, @NotPromoted Integer x) {
    @NotPromoted int n = (int) i;
    @NotPromoted Integer m = (Integer) x;
  }
}
