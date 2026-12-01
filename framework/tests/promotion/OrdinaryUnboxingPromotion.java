import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The Promotion Checker gives the qualifier @Promoted to the result of an unboxing conversion that
// is not part of an enhanced for loop.

public class OrdinaryUnboxingPromotion {

  void assignmentUnboxing(Integer boxed) {
    int x = boxed;
    // :: error: [assignment]
    @NotPromoted int y = x;
  }

  void noUnboxing(int unboxed) {
    int x = unboxed;
    @NotPromoted int y = x;
  }
}
