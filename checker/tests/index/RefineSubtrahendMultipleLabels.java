// @below-java17-jdk-skip-test

import org.checkerframework.checker.index.qual.NonNegative;

// A case with several labels does not refine the subtrahend of the selector by any one label.
public class RefineSubtrahendMultipleLabels {

  // If the selector is 0, then `l` is `a.length`.
  void multipleLabels(int[] a, @NonNegative int l) {
    switch (a.length - l) {
      case 0, 1:
        // :: error: [array.access.unsafe.high]
        int x = a[l];
        break;
      default:
        break;
    }
  }

  void singleLabel(int[] a, @NonNegative int l) {
    switch (a.length - l) {
      case 1:
        int x = a[l];
        break;
      default:
        break;
    }
  }
}
