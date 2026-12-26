import org.checkerframework.checker.signedness.qual.Signed;
import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;

// Java sign-extends the result of an unsigned cast when the result is widened.  For example, if `i`
// is 255, then `(int) (@Unsigned byte) i` is -1, so it is not @SignedPositive.
public class UnsignedCastWidening {
  void needSigned(@Signed int x) {}

  void widenedByte(@Unsigned int i) {
    @Unsigned int x = (int) (@Unsigned byte) i;
    // :: error: [argument]
    needSigned(x);
  }

  void widenedByteWideRange(@Unsigned @IntRange(from = 0, to = 1000) int i) {
    @Unsigned int x = (int) (@Unsigned byte) i;
    // :: error: [argument]
    needSigned(x);
  }

  void widenedInt(@Unsigned long l) {
    @Unsigned long y = (@Unsigned int) l;
    // :: error: [assignment]
    @Signed long z = y;
  }
}
