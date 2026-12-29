import org.checkerframework.common.value.qual.IntRange;

// Tests that this checker does not crash on a reference cast that always fails at run time because
// the operand's value does not have the cast type.
public class CastToIncompatibleType {

  void stringOperand() {
    Object o = "a";
    Integer i1 = (Integer) o;
    int i2 = (int) o;
    char c = (char) o;
    double d = (double) o;
    Boolean b = (Boolean) o;
  }

  void booleanOperand() {
    Object o = true;
    Integer i1 = (Integer) o;
    int i2 = (int) o;
    Character c = (Character) o;
  }

  void intOperand() {
    Object o = 1;
    Boolean b1 = (Boolean) o;
    boolean b2 = (boolean) o;
  }

  void doubleOperand() {
    Object o = 1.5;
    Boolean b1 = (Boolean) o;
    boolean b2 = (boolean) o;
  }

  void rangeOperand(
      @IntRange(from = 0, to = 3) Object narrow, @IntRange(from = 0, to = 300) Object wide) {
    Boolean b1 = (Boolean) narrow;
    boolean b2 = (boolean) narrow;
    Boolean b3 = (Boolean) wide;
    boolean b4 = (boolean) wide;
  }
}
