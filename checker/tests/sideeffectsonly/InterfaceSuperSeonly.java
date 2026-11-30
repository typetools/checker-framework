// `Iface.super`, where `Iface` is a superinterface of the current class, denotes the same object as
// `this`, so `this` covers what is reached through it.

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
}
