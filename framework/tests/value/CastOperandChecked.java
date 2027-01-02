import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.StringVal;

// Tests that this checker checks the operand of a cast, even if the cast type contains every value
// of the primitive type that the cast converts to.
public class CastOperandChecked {

  @IntRange(from = -1, to = 1000) int intResult(@StringVal("a") String s) {
    return 0;
  }

  @IntRange(from = 0, to = 10000000000L) long longResult(@StringVal("a") String s) {
    return 0;
  }

  void castToByte() {
    // :: error: [argument]
    byte b = (byte) intResult("b");
  }

  void castToChar() {
    // :: error: [argument]
    char c = (char) intResult("b");
  }

  void castToShort() {
    // :: error: [argument]
    short s = (short) longResult("b");
  }

  void castToInt() {
    // :: error: [argument]
    int i = (int) longResult("b");
  }

  void annotatedCastToByte() {
    // :: error: [argument]
    byte b = (@IntRange(from = -128, to = 127) byte) intResult("b");
  }
}
