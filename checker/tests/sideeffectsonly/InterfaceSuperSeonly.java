// `I.super`, for a direct superinterface `I`, denotes the same object as `this`.  So `this` covers
// what is reached through it, and a callee's side effect on its `this` is, at a call
// `I.super.m()`, a side effect on the caller's `this`.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class InterfaceSuperSeonly {

  static class Box {
    Object content;
  }

  interface Iface {
    Box BOX = new Box();

    @Pure
    default Box get() {
      return BOX;
    }

    @SideEffectsOnly("this")
    default void mutate() {}
  }

  static class Impl implements Iface {

    @SideEffectsOnly("this")
    void modifiesIfaceSuperGet() {
      Iface.super.get().content = null;
    }

    // `Iface.super.get()` invokes `Iface.get` directly, whereas `this.get()` dispatches on the
    // run-time class of the receiver, which might override `get`.
    @SideEffectsOnly("this.get()")
    void modifiesIfaceSuperGetNotListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      Iface.super.get().content = null;
    }

    @SideEffectsOnly("this")
    void callsIfaceSuperMutate() {
      Iface.super.mutate();
    }

    @SideEffectsOnly("this.get()")
    void callsIfaceSuperMutateNotListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      Iface.super.mutate();
    }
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

  interface GenericIface<T> {
    @Pure
    T held();

    @Pure
    default T get() {
      return held();
    }
  }

  // In this class, `GenericIface.super.get()` has type `Box`, not `T`, so it has a field `content`.
  static class GenericImpl implements GenericIface<Box> {
    Box b = new Box();

    @Override
    @Pure
    public Box held() {
      return b;
    }

    @SideEffectsOnly("GenericIface.super.get().content")
    void modifiesGenericIfaceSuperGetContent() {
      GenericIface.super.get().content = null;
    }

    @SideEffectsOnly("this.get().content")
    void modifiesThisGetContent() {
      this.get().content = null;
    }
  }
}
