// `I.super`, for a direct superinterface `I`, denotes the same object as `this`.  So a callee's
// side effect on its `this` is, at a call `I.super.m()`, a side effect on the caller's `this`.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class InterfaceSuperSeonly {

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

  interface J extends I {
    @Override
    @SideEffectsOnly("this.box()")
    default void clear() {
      I.super.clear();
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
    void callsInterfaceSuper() {
      I.super.clear();
    }

    @SideEffectsOnly("this.other")
    void callsInterfaceSuperOtherListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      I.super.clear();
    }
  }
}
