import org.checkerframework.checker.interning.qual.Interned;

// Assignment conversion narrows a constant of type char, short, or int to byte before boxing it
// (JLS 5.2), so Byte.valueOf(), which returns a cached object, boxes the value.
public class ConstantNarrowingToByte {
  static final char C = 1;
  static final short S = 1;

  void narrowToByte() {
    @Interned Byte b1 = (char) 1;
    @Interned Byte b2 = (short) 1;
    @Interned Byte b3 = 1;
    @Interned Object o = b1;
  }

  void narrowConstantVariableToByte() {
    @Interned Byte b1 = C;
    @Interned Byte b2 = S;
    final char localC = 2;
    @Interned Byte b3 = localC;
    @Interned Byte b4 = 'a';
  }

  void narrowToShort() {
    // A boxed short outside the range -128 to 127 is not interned.
    // :: error: [assignment]
    @Interned Short s = (char) 1000;
    @Interned Short s2 = (char) 1;
  }

  void widenToShort() {
    // Assignment conversion widens a constant byte to short before boxing it, so Short.valueOf(),
    // not Byte.valueOf(), boxes the value.  Short.valueOf() caches every byte value.
    Short s = (byte) 1;
    @Interned Object o = s;
  }
}
