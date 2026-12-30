// A constructor might store the object under construction in a field or in an array.  The
// constructor's permission to modify `this` does not extend to the enclosing instances of that
// object, no matter how the constructor refers to it.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class StoredThisSeonly {

  int count;

  interface Action {
    @SideEffectsOnly("this")
    void act();
  }

  @SideEffectsOnly("#1")
  static void bumpAll(Inner[] inners) {
    inners[0].bumpThroughThis();
  }

  @SideEffectsOnly("#1")
  static void bumpArgument(Inner inner) {
    inner.bumpThroughThis();
  }

  class Inner {

    int own;

    Inner self;

    Inner[] inners;

    Action action;

    @SideEffectsOnly("StoredThisSeonly.this")
    void bumpOuter() {
      count++;
    }

    @SideEffectsOnly("this")
    void bumpThroughThis() {
      count++;
    }

    @SideEffectsOnly("this.own")
    void bumpOwn() {
      own++;
    }

    @Pure
    Inner[] wrap(Inner i) {
      return i.inners;
    }

    // The object is stored in a field.
    @SideEffectsOnly("this")
    Inner(int i) {
      self = this;
      Inner alias = self;
      alias.own++;
      alias.bumpOwn();
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpOuter();
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpThroughThis();
      // :: error: (purity.unknown.sideeffectsonly)
      self.bumpOuter();
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(self);
    }

    // The object is stored in an array that a local variable holds.
    @SideEffectsOnly("this")
    Inner(long l) {
      inners = new Inner[1];
      Inner[] alias = inners;
      alias[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(alias);
      // :: error: (purity.unknown.sideeffectsonly)
      alias[0].bumpOuter();
    }

    // The object is stored in an array that a field holds.
    @SideEffectsOnly("this")
    Inner(char c) {
      inners = new Inner[1];
      inners[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(inners);
    }

    // A method call might return an array that holds its argument.
    @SideEffectsOnly("#1")
    Inner(Inner p) {
      Inner[] a = p.wrap(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(a);
      Inner[] ofP = p.wrap(p);
      bumpAll(ofP);
    }

    // Within a local class, `this` is an instance of the local class, not the object under
    // construction.
    @SideEffectsOnly("#1")
    Inner(Inner p, int i) {
      class Local implements Action {
        void save() {
          p.action = this;
        }

        @Override
        @SideEffectsOnly("this")
        public void act() {}
      }
      p.action.act();
    }

    // Within a local class, `Inner.this` is the object under construction.
    @SideEffectsOnly("#1")
    Inner(Inner p, long l) {
      class Local {
        void save() {
          p.self = Inner.this;
        }
      }
      // :: error: (purity.unknown.sideeffectsonly)
      p.self.bumpOuter();
    }

    // The annotation permits modification of the enclosing instance.
    @SideEffectsOnly("StoredThisSeonly.this")
    Inner(double d) {
      self = this;
      bumpArgument(self);
      inners = new Inner[1];
      inners[0] = this;
      bumpAll(inners);
    }
  }
}
