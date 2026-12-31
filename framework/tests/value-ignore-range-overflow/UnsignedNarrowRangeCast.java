import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that an `@Unsigned` cast of a range that is narrow enough to enumerate wraps, even with
// -AignoreRangeOverflow, and that the checker does not warn that such a cast is unsafe.
public class UnsignedNarrowRangeCast {

  void sameAsSigned(@IntRange(from = 256, to = 260) int i) {
    @IntVal({0, 1, 2, 3, 4}) byte b1 = (@Unsigned byte) i;
    byte b2 = (@Unsigned @IntRange(from = 0, to = 4) byte) i;
    // :: warning: [cast.unsafe]
    byte b3 = (@Unsigned @IntRange(from = 0, to = 3) byte) i;
  }

  void differentFromSigned(@IntRange(from = 254, to = 257) int i) {
    @IntVal({0, 1, 254, 255}) byte b1 = (@Unsigned byte) i;
    byte b2 = (@Unsigned @IntRange(from = 0, to = 255) byte) i;
  }

  void overflowIsNotDiscarded(@IntRange(from = 125, to = 130) int i) {
    byte b1 = (@Unsigned @IntRange(from = 125, to = 130) byte) i;
    // :: warning: [cast.unsafe]
    byte b2 = (@Unsigned @IntRange(from = 120, to = 127) byte) i;
  }

  // The cast type may give the values as signed values.
  void signedRepresentation(@IntRange(from = 250, to = 255) int i) {
    byte b = (@Unsigned @IntRange(from = -6, to = -1) byte) i;
  }
}
