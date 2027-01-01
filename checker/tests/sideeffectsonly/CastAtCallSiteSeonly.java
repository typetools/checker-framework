// A reference cast does not change which object a receiver, an argument, or an assignment target
// denotes.

import java.util.Collections;
import java.util.Iterator;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class CastAtCallSiteSeonly {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}

    @SideEffectsOnly("this")
    void bump() {
      val++;
    }
  }

  Object held = new Cell();

  @SideEffectsOnly("#1")
  static void touch(Cell c) {
    c.val++;
  }

  @SideEffectsOnly("this")
  void castOfPermittedField() {
    touch((Cell) this.held);
    ((Cell) this.held).bump();
    ((Cell) held).val = 1;
  }

  @SideEffectsOnly("this")
  void castOfParameter(Object p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    touch((Cell) p);
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Cell) p).bump();
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Cell) p).val = 1;
  }

  // The value of a cast of a `new` expression is a new object.
  @SideEffectsOnly("#1")
  void castOfNewObject(int[] a) {
    ((Cell) new Cell()).bump();
    ((Cell) (Object) (new Cell())).bump();
    touch((Cell) new Cell());
  }

  int count;

  class Inner {
    @SideEffectFree
    Inner() {}

    @SideEffectsOnly("this")
    void bumpThis() {
      count++;
    }

    @SideEffectsOnly("CastAtCallSiteSeonly.this")
    void bumpOuter() {
      count++;
    }

    class Innermost {
      @SideEffectFree
      Innermost() {}

      @SideEffectsOnly("Inner.this")
      void bumpInner() {
        bumpThis();
      }
    }
  }

  // The object is new, but its enclosing instance is not.
  @SideEffectsOnly("#1")
  void castOfNewInnerObject(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Inner) new Inner()).bumpThis();
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Inner) new Inner()).bumpOuter();
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Inner) new Inner()).new Innermost().bumpInner();
  }

  @SideEffectsOnly("this")
  void castOfNewInnerObjectPermitted() {
    ((Inner) new Inner()).bumpThis();
    ((Inner) new Inner()).bumpOuter();
    ((Inner) new Inner()).new Innermost().bumpInner();
  }

  class Bag implements Iterable<Object> {
    @SideEffectFree
    Bag() {}

    @Override
    @SideEffectsOnly("this")
    public Iterator<Object> iterator() {
      count++;
      return Collections.emptyIterator();
    }
  }

  @SideEffectsOnly("#1")
  void loopOverCastOfNewBag(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : (Bag) new Bag()) {}
  }

  @SideEffectsOnly("this")
  void loopOverCastOfNewBagPermitted() {
    for (Object o : (Bag) new Bag()) {}
  }

  static class Holder implements Iterable<Object> {
    Cell child;

    @SideEffectsOnly("this")
    Holder(Cell child) {
      this.child = child;
    }

    @SideEffectsOnly("this")
    void bumpChild() {
      child.val++;
    }

    @Override
    @SideEffectsOnly("this")
    public Iterator<Object> iterator() {
      child.val++;
      return Collections.emptyIterator();
    }
  }

  static class HolderUser {
    @SideEffectsOnly("#1")
    HolderUser(Holder h) {
      h.child.val++;
    }
  }

  @SideEffectsOnly("#1")
  static void touchChild(Holder h) {
    h.child.val++;
  }

  Cell cell = new Cell();

  // The new object holds `n`, which existed before the call.
  @SideEffectsOnly("this")
  void newObjectHoldsUnpermittedObject(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    touchChild(new Holder(n));
    // :: error: (purity.incorrect.sideeffectsonly)
    touchChild((Holder) new Holder(n));
    // :: error: (purity.incorrect.sideeffectsonly)
    touchChild(new Holder((Cell) (Object) n));
    // :: error: (purity.incorrect.sideeffectsonly)
    new Holder(n).bumpChild();
    // :: error: (purity.incorrect.sideeffectsonly)
    ((Holder) new Holder(n)).bumpChild();
    // :: error: (purity.incorrect.sideeffectsonly)
    new HolderUser(new Holder(n));
    // :: error: (purity.incorrect.sideeffectsonly)
    new HolderUser((Holder) new Holder(n));
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : new Holder(n)) {}
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : (Holder) new Holder(n)) {}
  }

  @SideEffectsOnly("this")
  void newObjectHoldsNewOrPermittedObject() {
    Cell fresh = new Cell();
    touchChild(new Holder(new Cell()));
    touchChild((Holder) new Holder(fresh));
    touchChild((Holder) new Holder(this.cell));
    ((Holder) new Holder(fresh)).bumpChild();
    ((Holder) new Holder(this.cell)).bumpChild();
    new HolderUser((Holder) new Holder(fresh));
    new HolderUser((Holder) new Holder(this.cell));
    for (Object o : (Holder) new Holder(fresh)) {}
    for (Object o : (Holder) new Holder(this.cell)) {}
  }
}
