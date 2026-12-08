// A callee's `@SideEffectsOnly("this.box()")` names the callee's `box`, and a caller's names the
// caller's `box`, which might override it.  On the same receiver, the two calls dispatch to the
// same implementation, so they denote the same object.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class OverridingMethodSeonly {

  static class Box {
    Object content;
  }

  interface I {
    @Pure
    Box box();

    @SideEffectsOnly("this.box()")
    default void clear() {
      box().content = null;
    }
  }

  static class C implements I {
    Box b = new Box();
    Box other = new Box();

    @Override
    @Pure
    public Box box() {
      return b;
    }

    @SideEffectsOnly("this.box()")
    void callsThisClear() {
      this.clear();
    }

    @SideEffectsOnly("this.box()")
    void callsImplicitClear() {
      clear();
    }

    @SideEffectsOnly("this.other")
    void callsThisClearOtherListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.clear();
    }

    // `c.box()` is not `this.box()`:  `c` might be a different object.
    @SideEffectsOnly("this.box()")
    void callsClearOnParameter(C c) {
      // :: error: (purity.incorrect.sideeffectsonly)
      c.clear();
    }

    @SideEffectsOnly("#1.box()")
    void callsClearOnParameterListed(C c) {
      c.clear();
    }
  }

  static class S {
    Box sBox = new Box();

    @Pure
    Box box() {
      return sBox;
    }

    @SideEffectsOnly("this.box()")
    void clear() {
      box().content = null;
    }
  }

  static class D extends S {
    Box b = new Box();

    @Override
    @Pure
    Box box() {
      return b;
    }

    // `super.clear()` invokes `S.clear` directly, but within it, `box()` dispatches on the run-time
    // class of the receiver, just as the caller's `this.box()` does.
    @SideEffectsOnly("this.box()")
    void callsSuperClear() {
      super.clear();
    }

    @SideEffectsOnly("this.box()")
    void callsThisClear() {
      this.clear();
    }
  }
}
