import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// An unsigned cast of an unknown value produces a value in the unsigned range of the cast type.
public class UnsignedUnknownOperandCast {

  void unsignedCast(@Unsigned int i, @Unsigned long l) {
    @IntRange(from = 0, to = 255) byte b = (@Unsigned byte) i;
    @IntRange(from = 0, to = 65535) short s = (@Unsigned short) l;
    @IntRange(from = 0, to = 4294967295L) int i2 = (@Unsigned int) l;
  }

  // The conversion produces a value in the cast type, so the cast is safe.
  void unsignedCastOfKnownValues(@IntVal({200, 210}) int i) {
    @IntVal({200, 210}) byte b = (@Unsigned byte) i;
  }

  // The operand of the unsigned cast has an inferred range that is wider than the cast type.
  void unsignedCastOfWideRange(@Unsigned int i, @Unsigned @IntRange(from = 0, to = 1000) int j) {
    @IntRange(from = 0, to = 255) byte b = (@Unsigned byte) (@Unsigned int) i;
    @IntRange(from = 0, to = 255) byte b2 = (@Unsigned byte) j;
    @IntRange(from = 0, to = 65535) short s = (@Unsigned short) j;
  }

  void signedCast(int i, long l) {
    // :: error: (assignment)
    @IntRange(from = 0, to = 255) byte b = (byte) i;
    // :: error: (assignment)
    @IntRange(from = 0, to = 65535) short s = (short) l;
  }
}
