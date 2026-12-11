import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;

// An unsigned cast of an unknown value produces a value in the unsigned range of the cast type.
public class UnsignedUnknownOperandCast {

  void unsignedCast(int i, long l) {
    @IntRange(from = 0, to = 255) byte b = (@Unsigned byte) i;
    @IntRange(from = 0, to = 65535) short s = (@Unsigned short) l;
    @IntRange(from = 0, to = 4294967295L) int i2 = (@Unsigned int) l;
  }

  void signedCast(int i, long l) {
    // :: error: (assignment)
    @IntRange(from = 0, to = 255) byte b = (byte) i;
    // :: error: (assignment)
    @IntRange(from = 0, to = 65535) short s = (short) l;
  }
}
