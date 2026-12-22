import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The Promotion Checker gives a widened array initializer the qualifier @Promoted.

public class ArrayInitializerWidening {

  void sameKind(int i) {
    var is = new int[] {i};
    @NotPromoted int j = is[0];
  }

  void widened(int i) {
    var ls = new long[] {i};
    // :: error: [assignment]
    @NotPromoted long l = ls[0];
  }

  void byteToLong() {
    var ls = new long[] {(byte) 65};
    // :: error: [assignment]
    @NotPromoted long l = ls[0];
  }

  // The CFG treats the conversion from byte to char (JLS 5.1.4) as a narrowing, not a widening,
  // and so does the type factory.
  void byteToChar() {
    var cs = new char[] {(byte) 65};
    @NotPromoted char c = cs[0];
  }
}
