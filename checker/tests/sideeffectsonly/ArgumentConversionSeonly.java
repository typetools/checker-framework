// Passing an argument to a formal parameter might convert the argument to a type in which it, or
// another operand that it is compared to, is rounded.  Then the callee's `@SideEffectsOnly`
// expression might denote a different location than the same expression over the arguments.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ArgumentConversionSeonly {

  static class Cell {
    int value;
  }

  static class Holder {
    Cell[] cells = {new Cell(), new Cell()};

    @Pure
    static int slot(boolean b) {
      return b ? 1 : 0;
    }

    @Pure
    static int slotOfDouble(double d) {
      return d == 16777216 ? 1 : 0;
    }
  }

  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void compareAsFloat(Holder h, float x, int y) {
    h.cells[Holder.slot(x == y)].value++;
  }

  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void compareAsDouble(Holder h, double x, long y) {
    h.cells[Holder.slot(x == y)].value++;
  }

  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void compareAsLong(Holder h, long x, int y) {
    h.cells[Holder.slot(x == y)].value++;
  }

  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(#2)]")
  static void passFloat(Holder h, float x) {
    h.cells[Holder.slotOfDouble(x)].value++;
  }

  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(#2)]")
  static void passDouble(Holder h, double x) {
    h.cells[Holder.slotOfDouble(x)].value++;
  }

  // If `x` is 16777216 and `y` is 16777217, then they are equal as floats but not as ints.
  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void intComparedAsFloat(Holder h, int x, int y) {
    // :: error: (purity.incorrect.sideeffectsonly)
    compareAsFloat(h, x, y);
  }

  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void floatComparedAsFloat(Holder h, float x, int y) {
    compareAsFloat(h, x, y);
  }

  // Converting `x` to double does not round it, but converting `y` to double might round `y`.
  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void otherOperandRounded(Holder h, int x, long y) {
    // :: error: (purity.incorrect.sideeffectsonly)
    compareAsDouble(h, x, y);
  }

  // Converting an int to a long does not round it.
  @SideEffectsOnly("#1.cells[Holder.slot(#2 == #3)]")
  static void intComparedAsLong(Holder h, int x, int y) {
    compareAsLong(h, x, y);
  }

  // No operation is involved, but `x` is rounded to a float before it is converted to a double.
  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(#2)]")
  static void intPassedAsFloat(Holder h, int x) {
    // :: error: (purity.incorrect.sideeffectsonly)
    passFloat(h, x);
  }

  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(#2)]")
  static void integerPassedAsFloat(Holder h, Integer x) {
    // :: error: (purity.incorrect.sideeffectsonly)
    passFloat(h, x);
  }

  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(#2)]")
  static void longPassedAsDouble(Holder h, long x) {
    // The parameter of `slotOfDouble()` is also a double, but the checker does not consider that.
    // :: error: (purity.incorrect.sideeffectsonly)
    passDouble(h, x);
  }

  // Converting an int to a double does not round it.
  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(#2)]")
  static void intPassedAsDouble(Holder h, int x) {
    passDouble(h, x);
  }

  // A float represents 16777216, but not 16777217, exactly.
  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(16777216)]")
  static void exactLiteralPassedAsFloat(Holder h) {
    passFloat(h, 16777216);
  }

  @SideEffectsOnly("#1.cells[Holder.slotOfDouble(16777217)]")
  static void roundedLiteralPassedAsFloat(Holder h) {
    // :: error: (purity.incorrect.sideeffectsonly)
    passFloat(h, 16777217);
  }
}
