import org.checkerframework.checker.nullness.qual.Nullable;

// A Boolean operand of a conditional expression whose type is boolean is unboxed, so the operand
// is non-null after it is evaluated.  In each method below, the other operand assigns b and has
// type boolean, so the conditional expression has type boolean.
public class ConditionalExpressionUnboxing {
  void trueOperand(boolean x, @Nullable Boolean b) {
    // :: error: [unboxing.of.nullable]
    boolean r = x ? b : !(b = false);
    b.toString();
  }

  void falseOperand(boolean x, @Nullable Boolean b) {
    // :: error: [unboxing.of.nullable]
    boolean r = x ? !(b = true) : b;
    b.toString();
  }

  // The type of `x ? b : null` is Boolean, so its operands are not unboxed.
  void referenceConditional(boolean x, @Nullable Boolean b) {
    Boolean r = x ? b : null;
    // :: error: [dereference.of.nullable]
    b.toString();
  }
}
