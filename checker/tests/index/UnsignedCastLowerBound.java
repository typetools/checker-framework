import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.MinLen;

// Java sign-extends the result of an unsigned cast when the result is widened.  For example, if `i`
// is 255, then `a[(@Unsigned byte) i]` accesses `a[-1]`.
public class UnsignedCastLowerBound {
  int index(int i, int @MinLen(256) [] a) {
    // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
    return a[(@Unsigned byte) i];
  }

  int indexVariable(int i, int @MinLen(256) [] a) {
    byte b = (@Unsigned byte) i;
    // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
    return a[b];
  }

  int indexWidened(int i, int @MinLen(256) [] a) {
    int b = (int) (@Unsigned byte) i;
    // :: error: [array.access.unsafe.low] :: error: [array.access.unsafe.high]
    return a[b];
  }

  int indexNestedCast(int i, int @MinLen(256) [] a) {
    // :: error: [array.access.unsafe.low]
    return a[(@Unsigned byte) (int) i];
  }

  // The range of the cast is that of the Java value, not [0, 255].
  void wideRange(@IntRange(from = 0, to = 1000) int i) {
    @IntRange(from = -128, to = 127) byte b = (@Unsigned byte) i;
  }

  // The cast wraps the range [256, 266] around to [0, 10].
  void wrappedRange(@IntRange(from = 256, to = 266) int i) {
    @IntRange(from = 0, to = 10) byte b = (@Unsigned byte) i;
  }

  // An unsigned cast is not a claim about the lower bound, so it yields no cast.unsafe warning.
  void noWarning(int i, long l) {
    Byte b = (@Unsigned byte) i;
    Short s = (@Unsigned short) i;
    Integer i2 = (@Unsigned int) l;
  }
}
