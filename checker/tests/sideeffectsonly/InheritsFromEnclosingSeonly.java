// An inner class that extends its enclosing class has two objects of the enclosing class's type:
// `this` and the enclosing instance.  `@SideEffectsOnly` checking distinguishes them.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class InheritsFromEnclosingSeonly {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}
  }

  int counter;

  Cell cell;

  @SideEffectsOnly("this")
  void bumpOuter() {
    counter++;
  }

  @Pure
  Cell pick(InheritsFromEnclosingSeonly o) {
    return o.cell;
  }

  class Inner extends InheritsFromEnclosingSeonly {
    // `counter` is inherited, so it is a field of `this`, not of the enclosing instance.
    @SideEffectsOnly("this")
    void bumpInherited() {
      counter++;
      this.counter++;
      super.counter++;
    }

    // An unqualified call to an inherited method is a call on `this`, not on the enclosing
    // instance.
    @SideEffectsOnly("this")
    void callInherited() {
      bumpOuter();
      this.bumpOuter();
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    void callInheritedWithEnclosingInstancePermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpOuter();
      InheritsFromEnclosingSeonly.this.bumpOuter();
    }

    // A call on `super` is a call on `this`, not on the enclosing instance.
    @SideEffectsOnly("this")
    void callSuper() {
      super.bumpOuter();
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    void callSuperWithEnclosingInstancePermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.bumpOuter();
    }

    // `super.counter` in the annotation is a field of `this`, not of the enclosing instance.
    @SideEffectsOnly("super.counter")
    void bumpSuperCounter() {
      counter++;
      this.counter++;
      super.counter++;
    }

    @SideEffectsOnly("super.counter")
    void bumpEnclosingCounterWithSuperCounterPermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.counter++;
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this.counter")
    void bumpSuperCounterWithEnclosingCounterPermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.counter++;
    }

    // A local variable that holds the enclosing instance does not hold `this`.
    @SideEffectsOnly("this.counter")
    void assignEnclosingCounterThroughAlias() {
      InheritsFromEnclosingSeonly target = InheritsFromEnclosingSeonly.this;
      // :: error: (purity.incorrect.sideeffectsonly)
      target.counter = 1;
    }

    @SideEffectsOnly("this.counter")
    void assignCounterThroughAliasOfThis() {
      InheritsFromEnclosingSeonly target = this;
      target.counter = 1;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void pickEnclosingInstance() {
      this.pick(InheritsFromEnclosingSeonly.this).val++;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void aliasOfPickEnclosingInstance() {
      Cell a = this.pick(InheritsFromEnclosingSeonly.this);
      a.val++;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void aliasOfPickThis() {
      Cell a = this.pick(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      a.val++;
    }

    // `this.pick(this)` might be a different cell than the one that the annotation lists.
    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void pickThis() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.pick(this).val++;
    }

    // The enclosing instance is reached through `this`.
    @SideEffectsOnly("this")
    void bumpEnclosing() {
      InheritsFromEnclosingSeonly.this.counter++;
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    void bumpThisPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.counter++;
    }
  }
}
