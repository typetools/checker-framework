import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The CFG treats the conversion from byte to char (JLS 5.1.4) as a narrowing, not a widening, and
// so does the type factory.  The Promotion Checker gives a widened value the qualifier @Promoted.
public class ByteToCharCast {
  void byteToChar(byte b) {
    @NotPromoted char c = (char) b;
  }

  void byteToInt(byte b) {
    // :: error: [assignment]
    @NotPromoted int i = (int) b;
  }
}
