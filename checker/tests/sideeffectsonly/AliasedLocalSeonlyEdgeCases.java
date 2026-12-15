// Edge cases of `@SideEffectsOnly` checking that involve aliases of local variables: inherited
// fields and methods, conditional arrays, stores through call results, boxed array indexes and
// dimensions, implicit enclosing instances, `catch` parameters, and `switch` selectors.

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

    Cell cell;

    @SideEffectsOnly("this")
    void bumpOuter() {
      counter++;
    }

    @Pure
    Cell pick(Outer o) {
      return o.cell;
    }

    class Inner extends Outer {
      // `counter` is inherited, so it is `this.counter`, not `Outer.this.counter`.
      @SideEffectsOnly("this")
      void bumpInherited() {
        counter++;
        this.counter++;
        super.counter++;
      }

      // An unqualified call to an inherited method is a call on `this`, not on `Outer.this`.
      @SideEffectsOnly("this")
      void callInherited() {
        bumpOuter();
        this.bumpOuter();
      }

      @SideEffectsOnly("Outer.this")
      void callInheritedWithEnclosingInstancePermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        bumpOuter();
        Outer.this.bumpOuter();
      }

      // A call on `super` is a call on `this`, not on `Outer.this`.
      @SideEffectsOnly("this")
      void callSuper() {
        super.bumpOuter();
      }

      @SideEffectsOnly("Outer.this")
      void callSuperWithEnclosingInstancePermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        super.bumpOuter();
      }

      // `super.counter` in the annotation is `this.counter`, not `Outer.this.counter`.
      @SideEffectsOnly("super.counter")
      void bumpSuperCounter() {
        counter++;
        this.counter++;
        super.counter++;
      }

      @SideEffectsOnly("super.counter")
      void bumpEnclosingCounterWithSuperCounterPermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        Outer.this.counter++;
      }

      @SideEffectsOnly("Outer.this.counter")
      void bumpSuperCounterWithEnclosingCounterPermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        super.counter++;
      }

      // A local variable that holds `Outer.this` does not hold `this`.
      @SideEffectsOnly("this.counter")
      void assignEnclosingCounterThroughAlias() {
        Outer target = Outer.this;
        // :: error: (purity.incorrect.sideeffectsonly)
        target.counter = 1;
      }

      @SideEffectsOnly("this.counter")
      void assignCounterThroughAliasOfThis() {
        Outer target = this;
        target.counter = 1;
      }

      @SideEffectsOnly("this.pick(Outer.this)")
      void pickEnclosingInstance() {
        Cell a = this.pick(Outer.this);
        a.val++;
      }

      // `this.pick(this)` might be a different cell than `this.pick(Outer.this)`.
      @SideEffectsOnly("this.pick(Outer.this)")
      void pickThis() {
        Cell a = this.pick(this);
        // :: error: (purity.incorrect.sideeffectsonly)
        a.val++;
      }

      // The enclosing instance is reached through `this`.
      @SideEffectsOnly("this")
      void bumpEnclosing() {
        Outer.this.counter++;
      }

      @SideEffectsOnly("Outer.this")
      void bumpThisPermittingEnclosing() {
        // :: error: (purity.incorrect.sideeffectsonly)
        this.counter++;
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
      int unrelated;

      // The implicit enclosing instance of the new object is `Outer.this`, as for
      // `Outer.this.new Counter()`.
      @SideEffectsOnly("Outer.this")
      void freshCounterOfPermittedEnclosingInstance() {
        Counter c = new Counter();
        c.bump();
        Counter d = Outer.this.new Counter();
        d.bump();
      }

      // `this.unrelated` does not cover `Outer.this`, though `this` would.
      @SideEffectsOnly("this.unrelated")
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

  // One branch reads a fresh cell from an inline array, and the other a permitted cell.
  @SideEffectsOnly("this")
  void inlineFreshArrayInConditionalArray(boolean flag) {
    modifyFirstElement(new Cell[] {(flag ? new Cell[] {new Cell()} : this.left)[0]});
  }

  @SideEffectsOnly("this")
  void inlineArrayWithParameterInConditionalArray(boolean flag, Cell[] p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {(flag ? new Cell[] {new Cell()} : p)[0]});
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {(flag ? new Cell[] {p[0]} : this.left)[0]});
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
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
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

  static class OtherException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    @SideEffectFree
    @SuppressWarnings("purity") // Throwable's constructor records the stack trace.
    OtherException() {}
  }

  RuntimeException savedOther;

  // The handler that publishes its parameter cannot catch the object that `a` holds: that object
  // is thrown in a different `try` statement.
  @SideEffectsOnly("this")
  void freshExceptionNotCaughtByHandlerOfAnotherTry(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      throw a;
    } catch (CellException ex) {
      // Nothing to do.
    }
    try {
      this.saved = null;
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // The handler that publishes its parameter cannot catch the object that `a` holds: that object
  // is not an `OtherException`.
  @SideEffectsOnly("this")
  void freshExceptionNotCaughtByHandlerOfAnotherType() {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      throw a;
    } catch (OtherException ex) {
      this.savedOther = ex;
    } catch (CellException ex) {
      // Nothing to do.
    }
    modifyChild(b);
  }

  // The `finally` block always throws, so the outer handler that publishes its parameter cannot
  // catch the object that `a` holds.
  @SideEffectsOnly("this")
  void freshExceptionDiscardedByFinally(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      try {
        throw a;
      } finally {
        throw new OtherException();
      }
    } catch (CellException ex) {
      this.saved = ex;
    } catch (OtherException ex) {
      // Nothing to do.
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // The `finally` block can complete normally, so the outer handler can catch the object that `a`
  // holds, and the store publishes it.
  @SideEffectsOnly("this")
  void freshExceptionPropagatedPastFinally(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      try {
        throw a;
      } finally {
        this.savedOther = null;
      }
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  @SideEffectFree
  static String tag(Cell[] a) {
    return "tag";
  }

  // The selector chooses a result, but it is not stored.
  @SideEffectsOnly("this")
  void freshArrayInSwitchSelector() {
    Cell[] a = {new Cell()};
    this.left =
        switch (tag(a)) {
          default -> this.right;
        };
    modifyFirstElement(a);
  }

  @SideEffectFree
  static Integer size(Cell[] a) {
    return a.length;
  }

  // A boxed array dimension is not stored in the new array.
  @SideEffectsOnly("this")
  void freshArrayInBoxedDimension() {
    Cell[] a = {new Cell()};
    this.left = new Cell[size(a)];
    modifyFirstElement(a);
  }
}
