import org.checkerframework.common.value.qual.IntRange;

// Tests casts from a reference type that is not a boxed type, such as Object or Number, to a
// numeric type.
public class CastReferenceToNumeric {

  void numberToInt(@IntRange(from = 0) Number n) {
    int i = (int) n;
  }

  void numberToInteger(@IntRange(from = 0) Number n) {
    Integer i = (Integer) n;
  }

  void objectToByte(@IntRange(from = 0) Object o) {
    byte b = (byte) o;
  }

  void objectToChar(@IntRange(from = 0) Object o) {
    char c = (char) o;
  }

  void refinedObjectToByte(int x) {
    if (x >= 0) {
      Object o = x;
      byte b = (byte) o;
    }
  }

  void annotatedCastToEveryByte(@IntRange(from = 0) Object o) {
    byte b = (@IntRange(from = -128, to = 127) byte) o;
  }

  void annotatedCastWithFewerValues(@IntRange(from = 0) Object o) {
    // :: warning: [cast.unsafe]
    int i = (@IntRange(from = 0, to = 100) int) o;
  }
}
