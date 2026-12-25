import org.checkerframework.checker.signedness.qual.Unsigned;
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

  // An unsigned cast is not a claim about the lower bound, so it yields no cast.unsafe warning.
  void noWarning(int i, long l) {
    Byte b = (@Unsigned byte) i;
    Short s = (@Unsigned short) i;
    Integer i2 = (@Unsigned int) l;
  }
}
