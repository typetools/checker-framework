import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// The effects of the code in a comparison determine which operands the comparison refines.
public class ComparisonCallEffects {

  @Nullable Object item;

  int counter;

  @SideEffectsOnly("this.counter")
  Object next() {
    counter++;
    return new Object();
  }

  @SideEffectsOnly("this.item")
  Object clearItem() {
    item = null;
    return new Object();
  }

  // A call that side-effects only `this.counter` does not change `this.item`.
  void sideEffectsOnlyOtherField() {
    if (item == next()) {
      item.toString();
    }
  }

  // A call that side-effects `this.item` might change it after the left operand reads it.
  void sideEffectsOnlySameField() {
    if (item == clearItem()) {
      // :: error: [dereference.of.nullable]
      item.toString();
    }
  }

  static @Nullable Object staticItem;

  // Not side-effect-free.
  ComparisonCallEffects qualify() {
    return this;
  }

  // The qualifier of a static field access is evaluated before the field is read.
  void staticFieldWithImpureQualifier() {
    if (qualify().staticItem != null) {
      staticItem.toString();
    }
  }

  // The right operand is evaluated after the static field is read.
  void staticFieldWithImpureRightOperand() {
    if (staticItem == qualify()) {
      // :: error: [dereference.of.nullable]
      staticItem.toString();
    }
  }

  static class Cursor {
    @Nullable Object value;

    // Not side-effect-free.
    @Deterministic
    @Nullable Object read() {
      return value;
    }
  }

  Cursor current = new Cursor();

  // The first call to `read()` might reassign `current`, so the second call might be on a
  // different object.
  void repeatedCallMightChangeItsReceiver() {
    if (current.read() != null) {
      // :: error: [dereference.of.nullable]
      current.read().toString();
    }
  }

  @Pure
  static @Nullable Object lookup(int i) {
    return null;
  }

  @Pure
  static Object nonNull(int i) {
    return "";
  }

  // The length of a fresh array depends only on its dimension.
  void freshArrayLength() {
    if (lookup(new int[1].length) != null) {
      lookup(new int[1].length).toString();
    }
  }

  // The right operand changes the dimension of the array in the left operand.
  void freshArrayLengthChangedDimension(int n) {
    if (lookup(new int[n].length) == nonNull(n = 1)) {
      // :: error: [dereference.of.nullable]
      lookup(new int[n].length).toString();
    }
  }
}
