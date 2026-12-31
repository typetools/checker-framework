import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.PolySameLen;
import org.checkerframework.checker.index.qual.SameLen;

// After an assignment whose warning is suppressed, the target has its declared type.
public class SameLenIncompatibleAssignment {

  void sameLen(int[] a, @NonNegative int n) {
    @SuppressWarnings("samelen:assignment") // test case
    int @SameLen("a") [] b = new int[n];
    int @SameLen("a") [] c = b;
  }

  int @PolySameLen [] polyUnknown(int @PolySameLen [] a, @NonNegative int n) {
    @SuppressWarnings("samelen:assignment") // test case
    int @PolySameLen [] b = new int[n];
    return b;
  }

  int @PolySameLen [] polySameLen(int @PolySameLen [] a, int @SameLen("#1") [] a2) {
    @SuppressWarnings("samelen:assignment") // test case
    int @PolySameLen [] b = a2;
    return b;
  }

  void notSuppressed(int[] a, @NonNegative int n) {
    // :: error: [assignment]
    int @SameLen("a") [] b = new int[n];
    int @SameLen("a") [] c = b;
  }
}
