import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// A cast to an integral type produces a value of that type, even if the operand's value is unknown.
public class UnknownOperandCast {

  void castToFullRange(int i, long l, double d) {
    byte b1 = (@IntRange(from = -128, to = 127) byte) i;
    short s1 = (@IntRange(from = -32768, to = 32767) short) l;
    char c1 = (@IntRange(from = 0, to = 65535) char) d;
    int i1 = (@IntRange(from = Integer.MIN_VALUE, to = Integer.MAX_VALUE) int) l;
  }

  void assignToFullRange(int i, long l, double d) {
    @IntRange(from = -128, to = 127) byte b = (byte) i;
    @IntRange(from = -32768, to = 32767) short s = (short) d;
    @IntRange(from = 0, to = 65535) char c = (char) l;
    @IntRange(from = Integer.MIN_VALUE, to = Integer.MAX_VALUE) int i2 = (int) d;
  }

  void referenceCast(Object o) {
    // A cast from Object is a reference cast, not a conversion, so it does not change the value.
    Integer i = (Integer) o;
    Character c = (Character) o;
  }

  void intersectionCast(Object o) {
    Integer i = (Integer & java.io.Serializable) o;
    Character c = (Character & java.io.Serializable) o;
  }

  int returnsInt(@IntVal(1) int x) {
    return x;
  }

  // A cast whose type is the full range of the cast type still checks its operand.
  void operandIsChecked() {
    // :: error: (argument)
    byte b = (byte) (int) returnsInt(2);
    // :: error: (argument)
    short s = (short) (int) returnsInt(2);
  }

  void notFullRange(int i) {
    // :: warning: (cast.unsafe)
    byte b1 = (@IntRange(from = 0, to = 127) byte) i;
    // :: error: (assignment)
    @IntRange(from = 0, to = 127) byte b2 = (byte) i;
  }

  // A cast to a floating-point type rounds.  For example, `(float) Integer.MAX_VALUE` is 2147483648.
  void roundedByFloat(int i) {
    // :: error: (assignment)
    @IntRange(from = Integer.MIN_VALUE, to = Integer.MAX_VALUE) long l1 = (long) (float) (int) i;
    @IntRange(from = Integer.MIN_VALUE, to = 2147483648L) long l2 = (long) (float) (int) i;
  }

  // Every int is exactly representable as a double.
  void intToDoubleIsExact(int i) {
    @IntRange(from = Integer.MIN_VALUE, to = Integer.MAX_VALUE) long l = (long) (double) (int) i;
  }

  // `(double) 9007199254740993L` is 9007199254740992.
  void roundedByDouble(@IntRange(from = 9007199254740993L, to = 9007199254741993L) long x) {
    // :: error: (assignment)
    @IntRange(from = 9007199254740993L, to = 9007199254741993L) long l1 = (long) (double) x;
    @IntRange(from = 9007199254740992L, to = 9007199254741992L) long l2 = (long) (double) x;
  }
}
