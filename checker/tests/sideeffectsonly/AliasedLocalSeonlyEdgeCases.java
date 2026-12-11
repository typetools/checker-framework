// Edge cases of `@SideEffectsOnly` checking that involve aliases of local variables: inherited
// fields, conditional arrays, stores through call results, boxed array indexes, implicit enclosing
// instances, and `catch` parameters.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class AliasedLocalSeonlyEdgeCases {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}
  }

  @SideEffectsOnly("#1")
  static void modifyFirstElement(Cell[] a) {
    a[0].val = 1;
  }

  static class Outer {
    int counter;

    class Inner extends Outer {
      // `counter` is inherited, so it is `this.counter`, not `Outer.this.counter`.
      @SideEffectsOnly("this")
      void bumpInherited() {
        counter++;
        this.counter++;
      }

      @SideEffectsOnly("this")
      void bumpEnclosing() {
        // :: error: (purity.incorrect.sideeffectsonly)
        Outer.this.counter++;
      }
    }

    class Counter {
      int count;

      @SideEffectFree
      Counter() {}

      @SideEffectsOnly("this")
      void bump() {
        count++;
      }
    }

    class Middle {
      // The implicit enclosing instance of the new object is `Outer.this`, as for
      // `Outer.this.new Counter()`.
      @SideEffectsOnly("Outer.this")
      void freshCounterOfPermittedEnclosingInstance() {
        Counter c = new Counter();
        c.bump();
        Counter d = Outer.this.new Counter();
        d.bump();
      }

      @SideEffectsOnly("this")
      void freshCounterOfUnpermittedEnclosingInstance() {
        Counter c = new Counter();
        // :: error: (purity.incorrect.sideeffectsonly)
        c.bump();
      }
    }
  }

  Cell[] left;
  Cell[] right;

  // Each branch reads a cell that the annotation permits to be modified.
  @SideEffectsOnly("this")
  void conditionalArrayInFreshArray(boolean flag) {
    modifyFirstElement(new Cell[] {(flag ? this.left : this.right)[0]});
  }

  @SideEffectsOnly("this")
  void conditionalArrayWithParameterInFreshArray(boolean flag, Cell[] p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {(flag ? this.left : p)[0]});
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {(flag ? p : this.right)[0]});
  }

  static class Saver {
    Cell[] saved;

    @SideEffectFree
    Saver() {}
  }

  static class Picker {
    @SideEffectFree
    Picker() {}

    @Pure
    Saver pick(Saver s) {
      return s;
    }
  }

  Saver dest;

  // `h.pick(this.dest)` is `this.dest`, so the store publishes the array that `b` holds.
  @SideEffectsOnly("this")
  void freshArrayStoredThroughCallResult(Cell n) {
    Picker h = new Picker();
    Cell[] a = {new Cell()};
    Cell[] b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.pick(this.dest).saved = a;
    this.dest.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  Cell[][] rows;

  @SideEffectFree
  static Integer index(Cell[] a) {
    return a.length - 1;
  }

  // A boxed index selects an element of `this.rows`; it does not store `n` into `a`'s array.
  @SideEffectsOnly("this")
  void freshArrayInBoxedIndex(Cell[] n) {
    Cell[] a = {new Cell()};
    this.rows[index(a)] = n;
    modifyFirstElement(a);
  }

  static class CellException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Cell[] child;

    @SideEffectFree
    @SuppressWarnings("purity") // Throwable's constructor records the stack trace.
    CellException() {}
  }

  @SideEffectsOnly("#1")
  static void modifyChild(CellException e) {
    e.child[0].val = 1;
  }

  CellException saved;

  // The `catch` parameter holds the object that `a` holds, and the store publishes it.
  @SideEffectsOnly("this")
  void freshExceptionPublishedThroughCatchParameter(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      throw a;
    } catch (CellException ex) {
      this.saved = ex;
    }
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The thrown object does not escape.
  @SideEffectsOnly("this")
  void freshExceptionCaughtLocally() {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      throw a;
    } catch (CellException ex) {
      // Nothing to do.
    }
    modifyChild(b);
  }

  // Assigning to a `catch` parameter changes only the parameter.
  @SideEffectsOnly("this")
  void rebindCatchParameter() {
    try {
      this.saved = null;
    } catch (CellException ex) {
      CellException fresh = new CellException();
      fresh.child = new Cell[] {new Cell()};
      ex = fresh;
      modifyChild(fresh);
    }
  }
}
