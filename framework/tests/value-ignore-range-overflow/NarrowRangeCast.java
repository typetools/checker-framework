import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that a cast ignores overflow for a range that is narrow enough to enumerate, as it does for
// a wider range.
public class NarrowRangeCast {

  void narrowRange(@IntRange(from = 120, to = 129) int i) {
    @IntRange(from = 120, to = 127) byte b1 = (byte) i;
    byte b2 = (@IntRange(from = 120, to = 127) byte) i;
    byte b3 = (@IntRange(from = 100, to = 127) byte) i;
    // :: warning: [cast.unsafe]
    byte b4 = (@IntRange(from = 120, to = 126) byte) i;
  }

  void widerRange(@IntRange(from = 120, to = 130) int i) {
    @IntRange(from = 120, to = 127) byte b1 = (byte) i;
    byte b2 = (@IntRange(from = 120, to = 127) byte) i;
    byte b3 = (@IntRange(from = 100, to = 127) byte) i;
    // :: warning: [cast.unsafe]
    byte b4 = (@IntRange(from = 120, to = 126) byte) i;
  }

  void otherCastTypes(
      @IntRange(from = 32766, to = 32769) int i,
      @IntRange(from = -1, to = 1) int j,
      @IntRange(from = 2147483646L, to = 2147483649L) long l) {
    @IntVal({32766, 32767}) short s = (short) i;
    @IntVal({0, 1}) char c = (char) j;
    @IntVal({2147483646, 2147483647}) int k = (int) l;
  }

  void intVal(@IntVal({127, 128}) int i) {
    // -AignoreRangeOverflow does not affect @IntVal.
    @IntVal({-128, 127}) byte b = (byte) i;
  }
}
