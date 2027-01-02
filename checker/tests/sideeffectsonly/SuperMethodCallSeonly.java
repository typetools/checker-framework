// `super.m()` invokes the superclass's `m` directly, whereas `this.m()` dispatches on the run-time
// class of the receiver, which might override `m`.  So the two calls can return different objects,
// and a `@SideEffectsOnly` annotation that lists one of them does not cover the other.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SuperMethodCallSeonly {

  static class Box {
    Object content;
    static Object shared;

    @SideEffectFree
    Box() {}
  }

  static class Super {
    Box box1 = new Box();
    Object f;

    @Pure
    Box get() {
      return box1;
    }

    @SideEffectsOnly("this.get()")
    void callsGet() {
      get().content = null;
    }

    @Pure
    final Box getFinal() {
      return box1;
    }

    Box fresh() {
      return new Box();
    }
  }

  static class Sub extends Super {
    Box box2 = new Box();

    // Hides `Super.f`, so that `super.f` is not parsed as `this.f`.
    Object f;

    @Override
    @Pure
    Box get() {
      return box2;
    }

    // `super.get()` is `box1`, but `this.get()` is `box2`.
    @SideEffectsOnly("this.get()")
    void modifiesSuperGet() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.get().content = null;
    }

    @SideEffectsOnly("super.get()")
    void modifiesThisGet() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.get().content = null;
    }

    @SideEffectsOnly("super.get()")
    void modifiesSuperGetAsListed() {
      super.get().content = null;
    }

    // `super` is the same object as `this`, so what is reached through `super.get()` is covered by
    // `this`.
    @SideEffectsOnly("this")
    void modifiesSuperGetThis() {
      super.get().content = null;
    }

    // No expression at a call site denotes the callee's `super.get()`, but the callee's receiver
    // reaches it.
    @SideEffectsOnly("super.get()")
    void annotatedWithSuperGet() {
      super.get().content = null;
    }

    // `super.get().shared` is a static field, which is not reached through the receiver.
    @SideEffectsOnly("super.get().shared")
    void annotatedWithSuperGetShared() {
      Box.shared = null;
    }

    // `fresh()` is not side-effect-free, so its result is not reached through the receiver.
    @SideEffectsOnly("super.fresh()")
    // :: error: (purity.impure.sideeffectsonly)
    void annotatedWithSuperFresh() {}

    // `getFinal()` cannot be overridden, so `super.getFinal()` and `this.getFinal()` are the same.
    @SideEffectsOnly("super.getFinal()")
    void modifiesThisGetFinal() {
      this.getFinal().content = null;
    }

    @SideEffectsOnly("super.f")
    void modifiesSuperField() {
      super.f = null;
    }

    // At a call of the form `super.m()`, the callee's `this.get()` dispatches virtually, so it is
    // the caller's `this.get()`, not the caller's `super.get()`.
    @SideEffectsOnly("super.get()")
    void callsThroughSuper() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.callsGet();
    }

    @SideEffectsOnly("#1")
    static void touch(Box b) {
      b.content = null;
    }

    // A `super.get()` that the caller passes as an argument still dispatches directly.
    @SideEffectsOnly("super.get()")
    void passesSuperGet() {
      touch(super.get());
    }

    @SideEffectsOnly("this.get()")
    void passesSuperGetThisGetListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      touch(super.get());
    }

    @SideEffectsOnly("super.get()")
    void passesThisGetSuperGetListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      touch(this.get());
    }

    // The receiver is this method's own `this`, so the callee's `super.get()` is this method's
    // `super.get()`.
    @SideEffectsOnly("super.get()")
    void callsSuperGetCalleeOnThis() {
      annotatedWithSuperGet();
      this.annotatedWithSuperGet();
      // A cast does not change the receiver.
      ((Sub) this).annotatedWithSuperGet();
    }

    @SideEffectsOnly("this.get()")
    void callsSuperGetCalleeOnThisThisGetListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      annotatedWithSuperGet();
    }

    // The receiver of a call to a method of `Sub` is `Sub.this`, not this class's own `this`.  So
    // the callee's `super.get()` is the `super.get()` of `Sub.this`, not of this class's `this`,
    // even though both invoke `Super.get()`.  No expression at the call site denotes it.
    class Inner extends Super {
      @SideEffectsOnly("super.get()")
      void callsSuperGetCalleeOnEnclosingInstance() {
        // :: error: (purity.unknown.sideeffectsonly)
        annotatedWithSuperGet();
        // :: error: (purity.unknown.sideeffectsonly)
        Sub.this.annotatedWithSuperGet();
      }

      // What `Sub.this` reaches is not covered by this class's own `this`.
      @SideEffectsOnly("this")
      void callsSuperGetCalleeOnEnclosingInstanceThisListed() {
        // :: error: (purity.unknown.sideeffectsonly)
        Sub.this.annotatedWithSuperGet();
      }

      // The receiver is this class's own `this`, so the callee's `super.get()` is this method's
      // `super.get()`.
      @SideEffectsOnly("super.get()")
      void callsSuperGetCalleeOnOwnThis() {
        clearsSuperGet();
      }

      @SideEffectsOnly("super.get()")
      void clearsSuperGet() {
        super.get().content = null;
      }
    }
  }

  // An inner class that extends its enclosing class: `Outer.this` has a supertype of `Inner`, but
  // it is a different object than `Inner`'s own `this`.
  static class Outer extends Super {
    @SideEffectsOnly("super.get()")
    void clearsSuperGet() {
      super.get().content = null;
    }

    class Inner extends Outer {
      @SideEffectsOnly("super.get()")
      void callsOnEnclosingInstance() {
        // :: error: (purity.unknown.sideeffectsonly)
        Outer.this.clearsSuperGet();
      }

      // What `Outer.this` reaches is not covered by `Inner`'s own `this`.
      @SideEffectsOnly("this")
      void callsOnEnclosingInstanceThisListed() {
        // :: error: (purity.unknown.sideeffectsonly)
        Outer.this.clearsSuperGet();
      }

      @SideEffectsOnly("super.get()")
      void callsOnOwnThis() {
        clearsSuperGet();
        this.clearsSuperGet();
        Inner.this.clearsSuperGet();
      }
    }
  }

  static class SubSub extends Sub {
    // The callee's `super.get()` invokes `Super.get()`, but this method's `super.get()` invokes
    // `Sub.get()`.
    @SideEffectsOnly("super.get()")
    void callsSuperGetCalleeThroughSuper() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.annotatedWithSuperGet();
    }

    @SideEffectsOnly("this")
    void callsSuperGetCalleeThroughSuperThisListed() {
      super.annotatedWithSuperGet();
    }
  }

  static class Base {
    Box box;

    @SideEffectsOnly("this")
    Base(Box box) {
      this.box = box;
    }

    @Pure
    Box get() {
      return box;
    }
  }

  static class Derived extends Base {
    @SideEffectsOnly("this")
    Derived(Box box) {
      super(box);
    }

    @SideEffectsOnly("super.get()")
    void annotatedWithSuperGet() {
      super.get().content = null;
    }
  }

  static class PickBase {
    @Pure
    Box pick(Box b) {
      return b;
    }
  }

  static class PickSub extends PickBase {
    @SideEffectsOnly("super.pick(#1)")
    void clearSuperPick(Box b) {
      super.pick(b).content = null;
    }

    // The receiver is this method's own `this`, so the callee's `super.pick(#1)` is this method's
    // `super.pick(b)`.  That is `b`, which `this` does not reach.
    @SideEffectsOnly("this")
    void callsClearSuperPick(Box b) {
      // :: error: (purity.incorrect.sideeffectsonly)
      clearSuperPick(b);
    }
  }

  static class Enclosing {
    class Root {
      // A box that the constructor allocates, so modifying it modifies only fresh state.
      Box box = new Box();

      @SideEffectsOnly("this")
      Root() {}

      @Pure
      Box get() {
        return box;
      }
    }

    class Mid extends Root {
      @SideEffectsOnly("super.get()")
      Mid() {
        super();
        super.get().content = null;
      }
    }
  }

  // The receiver of a qualified superclass constructor invocation `outer.super()` is the object
  // under construction, not `outer`, which is the enclosing instance of that object.
  static class QualifiedSuperCall extends Enclosing.Mid {
    @SideEffectsOnly("this")
    QualifiedSuperCall(Enclosing outer) {
      outer.super();
    }
  }

  // `Mid` inherits `Super.get()`, so `super.get()` and `this.get()` both invoke `Super.get()`
  // statically.  But `this.get()` dispatches on the run-time class of the receiver, which might be
  // `MidSub`, whereas `super.get()` always invokes `Super.get()`.
  static class Mid extends Super {
    @SideEffectsOnly("this.get()")
    void modifiesSuperGet() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.get().content = null;
    }

    @SideEffectsOnly("super.get()")
    void modifiesThisGet() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.get().content = null;
    }
  }

  static class MidSub extends Mid {
    Box box3 = new Box();

    @Override
    @Pure
    Box get() {
      return box3;
    }
  }

  static class Caller {
    // The callee's `super.get()` is reached through the callee's receiver, `s`.
    @SideEffectsOnly("#1")
    void callsSuperGetCallee(Sub s) {
      s.annotatedWithSuperGet();
    }

    @SideEffectsOnly("this")
    void callsSuperGetCalleeThisListed(Sub s) {
      // :: error: (purity.incorrect.sideeffectsonly)
      s.annotatedWithSuperGet();
    }

    // The receiver is an object that this method allocates, but the callee's `super.get()` is
    // `b`, which existed before the call.
    @SideEffectsOnly("this")
    void callsSuperGetCalleeOnNewObject(Box b) {
      // :: error: (purity.unknown.sideeffectsonly)
      new Derived(b).annotatedWithSuperGet();
      Derived d = new Derived(b);
      // :: error: (purity.unknown.sideeffectsonly)
      d.annotatedWithSuperGet();
    }

    // The callee's `super.get().shared` is the static field `Box.shared`, which the receiver `s`
    // does not reach.  (The parser represents a static field with its class as the receiver, so the
    // callee's expression contains no `super`.)
    @SideEffectsOnly("#1")
    void callsSuperGetSharedCallee(Sub s) {
      // :: error: (purity.incorrect.sideeffectsonly)
      s.annotatedWithSuperGetShared();
    }

    @SideEffectsOnly("#1")
    void callsSuperFreshCallee(Sub s) {
      // :: error: (purity.unknown.sideeffectsonly)
      s.annotatedWithSuperFresh();
    }

    // The callee's `super.getFinal()` is the same as `this.getFinal()`, which is viewpoint-adapted
    // to `s.getFinal()`.
    @SideEffectsOnly("#1.getFinal()")
    void callsSuperGetFinalCallee(Sub s) {
      s.modifiesThisGetFinal();
    }

    // The callee's `super.f` is `Super.f` of the callee's receiver, `s`.
    @SideEffectsOnly("#1")
    void callsSuperFieldCallee(Sub s) {
      s.modifiesSuperField();
    }

    // The callee's `super.f` is `Super.f` of the callee's receiver, `s`, not of the caller's
    // `this`.
    @SideEffectsOnly("this")
    void callsSuperFieldCalleeThisListed(Sub s) {
      // :: error: (purity.incorrect.sideeffectsonly)
      s.modifiesSuperField();
    }
  }
}
