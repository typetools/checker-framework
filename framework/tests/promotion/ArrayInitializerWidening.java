import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The Promotion Checker gives a widened array initializer the qualifier @Promoted.

public class ArrayInitializerWidening {

  void sameKind(int i) {
    var is = new int[] {i};
    @NotPromoted int j = is[0];
  }

  void widened(int i) {
    var ls = new long[] {i};
    // :: error: [assignment]
    @NotPromoted long l = ls[0];
  }
}
