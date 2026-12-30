// At a call that passes several arguments to a varargs formal parameter, an element of the
// parameter, such as `#1[0]`, is the corresponding argument.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class VarargsElementSeonly {

  static class Cell {
    int val;
  }

  @SideEffectsOnly("#1[0]")
  static void bumpFirst(Cell... cells) {
    cells[0].val++;
  }

  @SideEffectsOnly("#2[1]")
  static void bumpSecond(int i, Cell... cells) {
    cells[1].val++;
  }

  @SideEffectsOnly("#1")
  static void permitted(Cell c, Cell other) {
    bumpFirst(c);
    bumpFirst(c, other);
    bumpSecond(0, other, c);
    bumpFirst(new Cell[] {c, other});
  }

  @SideEffectsOnly("#1")
  static void notPermitted(Cell c, Cell other) {
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpFirst(other);
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpFirst(other, c);
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpSecond(0, c, other);
  }

  // The call passes an existing array rather than creating one.
  @SideEffectsOnly("#1")
  static void passesArray(Cell[] cells) {
    bumpFirst(cells);
  }

  // `bumpFirst` might assign `others[0]`, which might be the same location as `cells[0]`, so the
  // checker issues an error at the first call too.
  @SideEffectsOnly("#1")
  static void passesOtherArray(Cell[] cells, Cell[] others) {
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpFirst(cells);
    // :: error: (purity.incorrect.sideeffectsonly)
    bumpFirst(others);
  }

  static class Holder {
    @SideEffectsOnly("#1[0]")
    Holder(Cell... cells) {
      cells[0].val++;
    }
  }

  @SideEffectsOnly("#1")
  static void constructorCall(Cell c, Cell other) {
    new Holder(c, other);
    // :: error: (purity.incorrect.sideeffectsonly)
    new Holder(other, c);
  }

  @Pure
  static int slot(boolean b) {
    return b ? 1 : 0;
  }

  @SideEffectsOnly("#1[slot(#2[0] == #2[1])]")
  static void clearSlot(Cell[] cells, float... f) {
    cells[slot(f[0] == f[1])] = null;
  }

  // The call converts each `int` to a `float`, so the callee might compare different values.
  @SideEffectsOnly("#1[slot(#2 == #3)]")
  static void convertedElements(Cell[] cells, int i, int j) {
    // :: error: (purity.incorrect.sideeffectsonly)
    clearSlot(cells, i, j);
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirstNumber(float... f) {
    f[0] = 0;
  }

  // The callee modifies only the array that the call creates.
  @SideEffectsOnly("#1")
  static void modifiesOnlyNewArray(Cell unused, int i, float f) {
    clearFirstNumber(i);
    clearFirstNumber(f);
  }

  int count;

  @SideEffectsOnly("#1[0]")
  static void bumpFirstInner(Inner... inners) {
    inners[0].bumpOuter();
  }

  // A callee that may modify an array may also modify the objects in it.
  @SideEffectsOnly("#1")
  static void bumpInners(Inner... inners) {
    inners[0].bumpOuter();
  }

  @SideEffectsOnly("#1")
  static void bumpNestedInners(Inner[][] inners) {
    inners[0][0].bumpOuter();
  }

  class Inner {
    @SideEffectsOnly("this")
    void bumpOuter() {
      count++;
    }

    // A constructor's permission to modify `this` does not extend to the enclosing instance.
    @SideEffectsOnly("this")
    Inner(int i) {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirstInner(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpInners(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpInners(new Inner[] {this});
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpNestedInners(new Inner[][] {{this}});
    }

    @SideEffectsOnly("VarargsElementSeonly.this")
    Inner(String s) {
      bumpFirstInner(this);
      bumpInners(this);
      bumpInners(new Inner[] {this});
      bumpNestedInners(new Inner[][] {{this}});
    }
  }
}
