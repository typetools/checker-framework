import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The Promotion Checker gives the qualifier @Promoted to the loop variable of an enhanced for loop
// that unboxes each element.

public class EnhancedForUnboxingPromotion {

  void enhancedForUnboxing(Integer[] array) {
    for (int x : array) {
      // :: error: [assignment]
      @NotPromoted int j = x;
    }
  }

  void enhancedForWithoutUnboxing(int[] array) {
    for (int x : array) {
      @NotPromoted int j = x;
    }
  }
}
