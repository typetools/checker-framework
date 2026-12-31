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

  // A cast from a supertype of a boxed primitive also unboxes.
  void fromObject(@NotPromoted Object o) {
    @Promoted int n = (int) o;
    // :: error: [assignment]
    @NotPromoted int m = (int) o;
    @Promoted long l = (long) o;
  }

  void toBoolean(@NotPromoted Object o, @NotPromoted Boolean b) {
    @Promoted boolean b1 = (boolean) o;
    @Promoted boolean b2 = (boolean) b;
  }

  // A cast that does not unbox does not change the qualifier.
  void noUnboxing(@NotPromoted int i, @NotPromoted Integer x) {
    @NotPromoted int n = (int) i;
    @NotPromoted Integer m = (Integer) x;
  }

  // The unboxed value is @Promoted, so a cast to a @NotPromoted primitive type is unsafe.
  void explicitQualifier(@NotPromoted Object o, @NotPromoted Integer i, @NotPromoted Boolean b) {
    // :: warning: [cast.unsafe]
    @NotPromoted int fromObject = (@NotPromoted int) o;
    // :: warning: [cast.unsafe]
    @NotPromoted int fromInteger = (@NotPromoted int) i;
    // :: warning: [cast.unsafe]
    @NotPromoted boolean fromBoolean = (@NotPromoted boolean) b;
  }
}
