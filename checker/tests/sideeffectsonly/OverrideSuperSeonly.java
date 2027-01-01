// An overriding method's `super.f` is the same location as an overridden method's `this.f` when
// both name the same field.  A call whose receiver is `super` is not the same as one whose receiver
// is `this`, because `super.m()` invokes the superclass's `m` directly.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class OverrideSuperSeonly {

  static class Box {
    Object content;
  }

  static class Base {
    Object f;
    Object g;
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }
  }

  static class Mid extends Base {
    @SideEffectsOnly("this.f")
    void setF() {
      f = null;
    }

    @SideEffectsOnly("this.g")
    void setG() {
      g = null;
    }

    @SideEffectsOnly("this.get()")
    void clearGet() {
      get().content = null;
    }
  }

  static class Sub extends Mid {
    // Hides `Base.f`, so that `super.f` is not parsed as `this.f`.
    Object f;

    Box otherBox = new Box();

    @Override
    @Pure
    Box get() {
      return otherBox;
    }

    // `super.f` is `Base.f`, which `Mid.setF` permits.
    @Override
    @SideEffectsOnly("super.f")
    void setF() {
      super.f = null;
    }

    // `super.f` is `Base.f`, which `Mid.setG` does not permit.
    @Override
    @SideEffectsOnly("super.f")
    // :: error: (purity.sideeffectsonly.overriding)
    void setG() {
      super.f = null;
    }

    // `super.get()` is `box`, but `Mid.clearGet` permits `this.get()`, which is `otherBox` here.
    @Override
    @SideEffectsOnly("super.get()")
    // :: error: (purity.sideeffectsonly.overriding)
    void clearGet() {
      super.get().content = null;
    }
  }

  static final class FinalSub extends Mid {
    // `FinalSub` is final and does not override `get()`, so `super.get()` is `this.get()`, which
    // `Mid.clearGet` permits.
    @Override
    @SideEffectsOnly("super.get()")
    void clearGet() {
      super.get().content = null;
    }
  }

  static final class FinalOverridingSub extends Mid {
    Box otherBox = new Box();

    @Override
    @Pure
    Box get() {
      return otherBox;
    }

    // `FinalOverridingSub` overrides `get()`, so `super.get()` is `box`, but `Mid.clearGet`
    // permits `this.get()`, which is `otherBox` here.
    @Override
    @SideEffectsOnly("super.get()")
    // :: error: (purity.sideeffectsonly.overriding)
    void clearGet() {
      super.get().content = null;
    }
  }

  static class Outer {
    Object f;

    class P extends Outer {
      // `Outer.this` is the enclosing instance, not the receiver.
      @SideEffectsOnly("Outer.this.f")
      void m() {
        Outer.this.f = null;
      }
    }

    class Q extends P {
      // `super.f` is the receiver's own field, which `P.m` does not permit.
      @Override
      @SideEffectsOnly("super.f")
      // :: error: (purity.sideeffectsonly.overriding)
      void m() {
        super.f = null;
      }
    }
  }
}
