import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.StringVal;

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

  void unsignedCastToEveryByte(@IntRange(from = 125, to = 130) Number n) {
    byte b = (@Unsigned @IntRange(from = -128, to = 127) byte) n;
  }

  void unsignedCastWithFewerValues(@IntRange(from = 125, to = 130) Number n) {
    // :: warning: [cast.unsafe]
    byte b = (@Unsigned @IntRange(from = 120, to = 127) byte) n;
  }

  void intValToEveryByte(@IntVal({125, 130}) Number n) {
    byte b = (@IntRange(from = -128, to = 127) byte) n;
  }

  void intValWithFewerValues(@IntVal({1, 2}) Object o) {
    // :: warning: [cast.unsafe]
    int i = (@IntVal(1) int) o;
  }

  void stringValToInt(@StringVal("a") Object o) {
    // :: warning: [cast.unsafe]
    int i = (@IntRange(from = 0, to = 100) int) o;
  }
}
