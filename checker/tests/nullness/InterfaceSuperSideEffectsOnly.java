// `Iface.super`, where `Iface` is a superinterface of the current class, denotes the same object as
// `this`, so a call that side-effects `this` discards refinements of what is reached through
// `Iface.super`.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class InterfaceSuperSideEffectsOnly {

  static class Box {
    @Nullable Object content;
  }

  interface Iface {
    Box BOX = new Box();

    @Pure
    default Box get() {
      return BOX;
    }
  }

  static class Impl implements Iface {

    @SideEffectsOnly("this")
    void modify() {}

    void test() {
      if (Iface.super.get().content != null) {
        Iface.super.get().content.toString();
        modify();
        // :: error: (dereference.of.nullable)
        Iface.super.get().content.toString();
      }
    }
  }
}
