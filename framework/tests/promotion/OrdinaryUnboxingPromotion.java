import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The Promotion Checker gives the qualifier @Promoted to the result of an unboxing conversion that
// is not part of an enhanced for loop.

public class OrdinaryUnboxingPromotion {

  void assignmentUnboxing(Integer boxed) {
    int x = boxed;
    // :: error: [assignment]
    @NotPromoted int y = x;
  }

  // The store holds a value for the explicit call `boxed.intValue()`, and the unboxing of `boxed`
  // is a call with the same key.  The unboxing must not keep that stored value's qualifier.
  // The explicit call is not an unboxing conversion, so its result is not promoted.
  void explicitCallThenUnboxing(Integer boxed) {
    int z = boxed.intValue();
    @NotPromoted int w = z;
    int x = boxed;
    // :: error: [assignment]
    @NotPromoted int y = x;
  }

  void noUnboxing(int unboxed) {
    int x = unboxed;
    @NotPromoted int y = x;
  }
}
