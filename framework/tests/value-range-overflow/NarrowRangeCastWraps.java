import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that, without -AignoreRangeOverflow, a cast wraps each value of a range that is narrow
// enough to enumerate.
public class NarrowRangeCastWraps {

  void intToByte(@IntRange(from = 200, to = 205) int i) {
    @IntVal({-56, -55, -54, -53, -52, -51}) byte b = (byte) i;
  }

  void longToInt(@IntRange(from = 4294967296L, to = 4294967300L) long l) {
    @IntVal({0, 1, 2, 3, 4}) int x = (int) l;
  }

  void rangeCast(@IntRange(from = 127, to = 128) int a, @IntRange(from = 128, to = 129) int b) {
    @IntRange(from = 0, to = 128)
    // :: error: [assignment]
    byte c = (byte) a;
    // (byte) a is @IntVal({-128, 127}) because of casting

    @IntRange(from = -128, to = -127) byte d = (byte) b;
  }
}
