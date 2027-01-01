// Edge cases of `@SideEffectsOnly` checking that involve aliases of local variables:
// conditional arrays, stores through call results, boxed array indexes and dimensions, implicit
// enclosing instances, `catch` parameters, `switch` selectors, and assignment expressions.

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

  // The value of an assignment expression is the value of its right-hand side, so the store into
  // `this.left` publishes `this.right`, not the array that `a` holds.
  @SideEffectsOnly("this")
  void assignmentExpressionPublishesRightHandSide(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    this.left = (b = this.right);
    this.right[0] = n;
    modifyFirstElement(a);
  }

  @SideEffectsOnly("#1")
  static void modifyFirstOfFirst(Cell[][] a, Object unused) {
    a[0][0].val = 1;
  }

  @SideEffectsOnly("#1[0]")
  static void modifyFirstVarargsElement(Cell[][]... a) {
    a[0][0][0].val = 1;
  }

  static class FirstVarargsElementModifier {
    @SideEffectsOnly("#1[0]")
    FirstVarargsElementModifier(Cell[][]... a) {
      a[0][0][0].val = 1;
    }
  }

  // The array that the first argument holds is also `this.left`, into which the second argument
  // stores `n`.
  @SideEffectsOnly("this")
  void argumentStoresIntoPublishedArray(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstOfFirst(new Cell[][] {this.left = new Cell[1]}, this.left[0] = n);
  }

  @SideEffectsOnly("this")
  void varargsArgumentStoresIntoPublishedArray(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstVarargsElement(
        new Cell[][] {this.left = new Cell[1]}, new Cell[][] {new Cell[] {this.left[0] = n}});
  }

  @SideEffectsOnly("this")
  void constructorArgumentStoresIntoPublishedArray(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new FirstVarargsElementModifier(
        new Cell[][] {this.left = new Cell[1]}, new Cell[][] {new Cell[] {this.left[0] = n}});
  }

  @SideEffectsOnly("this")
  void argumentStoresIntoArrayOfLocal(Cell n) {
    Cell[] a;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstOfFirst(new Cell[][] {a = new Cell[1]}, a[0] = n);
  }

  @SideEffectsOnly("this")
  void storeIntoPublishedArrayWithinArrayOfLocal(Cell n) {
    Cell[][] a = {this.left = new Cell[1]};
    this.left[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstOfFirst(a, null);
  }

  @SideEffectsOnly("this")
  void elementOfPublishedArrayInFreshArray(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {(this.left = new Cell[] {new Cell()})[index(this.left[0] = n)]});
  }

  @Pure
  static int index(Object unused) {
    return 0;
  }

  @SideEffectsOnly("this")
  void argumentStoresFreshIntoPublishedArray() {
    modifyFirstOfFirst(new Cell[][] {this.left = new Cell[1]}, this.left[0] = new Cell());
  }

  // Nothing is stored into the published array.
  @SideEffectsOnly("this")
  void argumentDoesNotStoreIntoPublishedArray(Cell n) {
    modifyFirstOfFirst(new Cell[][] {this.left = new Cell[1]}, new Cell[] {n});
  }

  @SideEffectsOnly("this")
  void argumentStoresPermittedIntoPublishedArray() {
    // This is a false positive.  The annotation permits modifying `this.right[0]`, but the
    // assignments to `this.left` and `this.left[0]` might have changed which object it denotes.
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstOfFirst(new Cell[][] {this.left = new Cell[1]}, this.left[0] = this.right[0]);
  }

  int[] counts;

  @SideEffectsOnly("#1")
  static void modifyFirstCount(int[][] a, Object unused) {
    a[0][0] = 1;
  }

  // An `int[]` cannot hold `n`.
  @SideEffectsOnly("this")
  void argumentStoresIntoOtherPublishedArray(Cell n) {
    modifyFirstCount(new int[][] {this.counts = new int[1]}, this.left[0] = n);
  }

  int[][] countRows;

  @SideEffectsOnly("#1")
  static void modifyFirstRow(int[][][] a, Object unused) {
    a[0][0][0] = 1;
  }

  // An `int[][]` can hold `n`.
  @SideEffectsOnly("this")
  void argumentStoresRowIntoPublishedArray(int[] n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstRow(new int[][][] {this.countRows = new int[1][]}, this.countRows[0] = n);
  }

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

  // The value of the assignment expression is a new array that the assignment also publishes.
  @SideEffectsOnly("this")
  void freshArrayPublishedByAssignmentExpression(Cell n) {
    Cell[] a = (this.left = new Cell[1]);
    this.left[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // The new array is stored only into a new object.
  @SideEffectsOnly("this")
  void freshArrayStoredInFreshObjectByAssignmentExpression(Cell n) {
    Cell[][] box = new Cell[1][];
    Cell[] a = (box[0] = new Cell[] {new Cell()});
    this.left[0] = n;
    modifyFirstElement(a);
  }

  // Each branch is `box`, so the store replaces an element of `box` rather than modifying `clean`.
  @SideEffectsOnly("this")
  void storeThroughEquivalentConditionalReceiver(Cell n, boolean flag) {
    Cell[] clean = {new Cell()};
    Cell[][] box = {clean};
    // The checker does not determine that the receiver is a new array.
    // :: error: (purity.incorrect.sideeffectsonly)
    (flag ? box : box)[0] = new Cell[] {n};
    modifyFirstElement(clean);
  }

  @SideEffectsOnly("this")
  void deepStoreThroughEquivalentConditionalReceiver(Cell n, boolean flag) {
    Cell[] row = {new Cell()};
    Cell[][] box = {row};
    // :: error: (purity.incorrect.sideeffectsonly)
    (flag ? box : box)[0][0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(row);
  }

  // The alternatives of an expression of primitive type are not objects.
  @SideEffectsOnly("this")
  void primitiveAlternatives(boolean flag) {
    int x = flag ? 0 : 1;
    int y = (x = 2);
    this.total = flag ? x : y;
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

  // The constructor of a local class runs where the object is created, so a `catch` clause that
  // encloses the creation might catch a value that the constructor throws.
  @SideEffectsOnly("this")
  void freshExceptionThrownByLocalConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      class Raising {
        @SideEffectFree
        Raising() {
          throw a;
        }
      }
      new Raising();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The class whose constructor throws is a member of a local class.
  @SideEffectsOnly("this")
  void freshExceptionThrownByMemberOfLocalClass(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Wrapper {
      @SideEffectFree
      Wrapper() {}

      class Raising {
        @SideEffectFree
        Raising() {
          throw a;
        }
      }
    }
    try {
      new Wrapper().new Raising();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The constructor throws its argument, which is the object that `a` holds.
  @SideEffectsOnly("this")
  void freshExceptionPassedToThrowingLocalConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising(int unused, CellException e) {
        throw e;
      }
    }
    try {
      new Raising(0, a);
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The constructor creates an object whose constructor throws the object that `a` holds.
  @SideEffectsOnly("this")
  void freshExceptionThrownByNestedCreation(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising() {
        throw a;
      }
    }
    class Wrapping {
      @SideEffectFree
      Wrapping() {
        new Raising();
      }
    }
    try {
      new Wrapping();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The constructor that throws the object that `a` holds is not the one that runs.
  @SideEffectsOnly("this")
  void freshExceptionThrownByOtherConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising() {
        throw a;
      }

      @SideEffectFree
      Raising(int ignored) {}
    }
    try {
      new Raising(0);
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // The constructor that runs delegates to the one that throws the object that `a` holds.
  @SideEffectsOnly("this")
  void freshExceptionThrownByDelegatedConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising(int ignored) {
        this(a);
      }

      @SideEffectFree
      Raising(CellException e) {
        throw e;
      }
    }
    try {
      new Raising(0);
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The constructor catches the object that it throws, so the outer handler cannot catch it.
  @SideEffectsOnly("this")
  void freshExceptionCaughtWithinLocalConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising() {
        try {
          throw a;
        } catch (CellException ignored) {
          // Nothing to do.
        }
      }
    }
    try {
      new Raising();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // The constructor rethrows the object that it catches.
  @SideEffectsOnly("this")
  void freshExceptionRethrownWithinLocalConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising() {
        try {
          throw a;
        } catch (CellException caught) {
          throw caught;
        }
      }
    }
    try {
      new Raising();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // The constructor rethrows the object that it catches, through a copy of the `catch` parameter.
  @SideEffectsOnly("this")
  void freshExceptionCopiedThenRethrownWithinLocalConstructor(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    class Raising {
      @SideEffectFree
      Raising() {
        try {
          throw a;
        } catch (CellException caught) {
          CellException copy = caught;
          throw copy;
        }
      }
    }
    try {
      new Raising();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  // A lambda body does not run where the lambda is declared, so a `catch` clause that encloses the
  // declaration cannot catch a value that the body throws.
  @SideEffectsOnly("this")
  void freshExceptionThrownByDormantLambda(Cell n) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      Runnable dormant =
          () -> {
            throw a;
          };
      throw new CellException();
    } catch (CellException ex) {
      this.saved = ex;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved.child[0] = n;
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
  void freshExceptionNotCaughtByHandlerOfAnotherType(Cell n) {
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
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // The cast's type, not the type of `a`, determines which handlers might catch the thrown value.
  @SideEffectsOnly("this")
  void castFreshExceptionNotCaughtByHandlerOfAnotherType(Cell n) {
    RuntimeException a = new CellException();
    CellException b = (CellException) a;
    b.child = new Cell[] {new Cell()};
    try {
      throw (CellException) a;
    } catch (OtherException ex) {
      this.savedOther = ex;
    } catch (CellException ex) {
      // Nothing to do.
    }
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // Each alternative of a thrown conditional expression is matched against the handlers
  // separately, so the handler that publishes its parameter cannot catch the object that `a` holds.
  @SideEffectsOnly("this")
  void freshExceptionInConditionalNotCaughtByHandlerOfAnotherType(Cell n, boolean flag) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      throw flag ? a : new OtherException();
    } catch (OtherException ex) {
      this.savedOther = ex;
    } catch (CellException ex) {
      // Nothing to do.
    }
    this.saved.child[0] = n;
    modifyChild(b);
  }

  // The cast fails for the object that `a` holds, so the handler that publishes its parameter
  // cannot catch that object.
  @SideEffectsOnly("this")
  void castConditionalExceptionNotCaughtByHandlerOfCastType(Cell n, boolean flag) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      throw (OtherException) (flag ? (RuntimeException) new OtherException() : a);
    } catch (OtherException ex) {
      this.savedOther = ex;
    } catch (ClassCastException ex) {
      // Nothing to do.
    }
    this.saved.child[0] = n;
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

  // Both branches of the `finally` block throw, so it cannot complete normally either.
  @SideEffectsOnly("this")
  void freshExceptionDiscardedByFinallyWithBranches(Cell n, boolean flag) {
    CellException a = new CellException();
    a.child = new Cell[] {new Cell()};
    CellException b = a;
    try {
      try {
        throw a;
      } finally {
        if (flag) {
          throw new OtherException();
        } else {
          throw new OtherException();
        }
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
  static Boolean choose(Cell[] a) {
    return Boolean.TRUE;
  }

  // The condition chooses a result, but it is not stored, even though it is a boxed `Boolean`.
  @SideEffectsOnly("this")
  void freshArrayInBoxedCondition(Cell n) {
    Cell[] a = {new Cell()};
    this.left = choose(a) ? this.right : null;
    this.rows[0][0] = n;
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void freshArrayInResultOfConditional(Cell n, boolean flag) {
    Cell[] a = {new Cell()};
    this.left = flag ? a : null;
    this.rows[0][0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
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

  int total;

  @SideEffectsOnly("#1")
  static void bumpFirst(Bumper[] a) {
    a[0].bump();
  }

  @SideEffectsOnly("#1")
  static void bumpAll(Bumper... a) {
    a[0].bump();
  }

  class Bumper {
    @SideEffectsOnly("this")
    void bump() {
      total++;
    }

    // A callee that may modify an array may modify the enclosing instance of an element of the
    // array.  A constructor's permission to modify `this` does not extend to that instance, which
    // existed before the call.
    @SideEffectsOnly("this")
    Bumper(int i) {
      Bumper alias = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirst(new Bumper[] {this});
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirst(new Bumper[] {alias});
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirst((Bumper[]) new Bumper[] {this});
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(alias);
      Bumper[] a = {this};
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirst(a);
    }

    @SideEffectsOnly("AliasedLocalSeonlyEdgeCases.this")
    Bumper(String s) {
      Bumper alias = this;
      bumpFirst(new Bumper[] {this});
      bumpFirst(new Bumper[] {alias});
      bumpAll(this);
      bumpAll(alias);
      Bumper[] a = {this};
      bumpFirst(a);
    }
  }

  // An object of a static class has no enclosing instance.
  static class StaticElement {
    int count;

    @SideEffectsOnly("#1")
    static void bumpFirst(StaticElement[] a) {
      a[0].count++;
    }

    @SideEffectsOnly("this")
    StaticElement() {
      bumpFirst(new StaticElement[] {this});
      StaticElement[] a = {this};
      bumpFirst(a);
    }
  }

  static class CellOwner {
    Cell child;

    @SideEffectsOnly("this")
    CellOwner(Cell child) {
      this.child = child;
    }

    class Toucher {
      @SideEffectFree
      Toucher() {}

      @SideEffectsOnly("CellOwner.this")
      Toucher(int i) {
        child.val++;
      }

      @SideEffectsOnly("CellOwner.this")
      void touch() {
        child.val++;
      }
    }
  }

  Cell cell;

  // The new enclosing instance might hold `n`, which existed before the call.
  @SideEffectsOnly("this")
  void newEnclosingInstanceHoldsPreExistingObject(Cell n) {
    CellOwner.Toucher t = (new CellOwner(n)).new Toucher();
    CellOwner.Toucher alias = t;
    // :: error: (purity.unknown.sideeffectsonly)
    alias.touch();
    // :: error: (purity.unknown.sideeffectsonly)
    (new CellOwner(n)).new Toucher(0);
  }

  @SideEffectsOnly("this")
  void newEnclosingInstanceHoldsNewOrPermittedObject() {
    CellOwner.Toucher t = (new CellOwner(new Cell())).new Toucher();
    CellOwner.Toucher alias = t;
    alias.touch();
    (new CellOwner(new Cell())).new Toucher(0);
    CellOwner.Toucher t2 = (new CellOwner(this.cell)).new Toucher();
    t2.touch();
  }

  // Each possible value of `chosen` is either new or permitted, though not every one is new and not
  // every one is permitted.
  @SideEffectsOnly("this")
  void arrayHoldsNewOrPermittedLocal(boolean flag) {
    Cell fresh = new Cell();
    Cell chosen = flag ? fresh : this.cell;
    Cell alias = chosen;
    Cell[] cells = {chosen};
    modifyFirstElement(cells);
    Cell[] aliasCells = {alias};
    modifyFirstElement(aliasCells);
    modifyFirstElement(new Cell[] {chosen});
  }

  @SideEffectsOnly("this")
  void arrayHoldsNewOrUnpermittedLocal(boolean flag, Cell p) {
    Cell fresh = new Cell();
    Cell chosen = flag ? fresh : p;
    Cell[] cells = {chosen};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(cells);
  }

  @SideEffectsOnly("this")
  void arrayHoldsPermittedOrUnpermittedLocal(boolean flag, Cell p) {
    Cell chosen = this.cell;
    if (flag) {
      chosen = p;
    }
    Cell[] cells = {chosen};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(cells);
  }
}
