// A `super.f` that a caller passes to a constructor is the same location as `this.f`, just as it is
// when the caller passes it to a method.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ConstructorSuperArgumentSeonly {

  static class Box {
    Object content;
  }

  static class Holder {
    @SideEffectsOnly("#1")
    Holder(Box b) {
      b.content = null;
    }
  }

  @SideEffectsOnly("#1")
  static void touch(Box b) {
    b.content = null;
  }

  static class Super {
    Box f = new Box();
  }

  static class Sub extends Super {
    // Hides `Super.f`, so that `super.f` is not parsed as `this.f`.
    Box f = new Box();

    @SideEffectsOnly("super.f")
    void passesSuperFieldToMethod() {
      touch(super.f);
    }

    @SideEffectsOnly("super.f")
    void passesSuperFieldToConstructor() {
      new Holder(super.f);
    }

    // `super.f` is `Super.f`, but `this.f` is `Sub.f`.
    @SideEffectsOnly("this.f")
    void passesSuperFieldToConstructorThisFieldListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      new Holder(super.f);
    }
  }

  static class SubNoHiding extends Super {
    @SideEffectsOnly("this.f")
    void passesSuperFieldToConstructor() {
      new Holder(super.f);
    }

    @SideEffectsOnly("super.f")
    void passesThisFieldToConstructor() {
      new Holder(this.f);
    }
  }

  static class SuperWithGetters {
    Box box = new Box();

    @Pure
    final Box getFinal() {
      return box;
    }

    @Pure
    Box getOverridable() {
      return box;
    }
  }

  static class SubWithGetters extends SuperWithGetters {
    // `getFinal()` cannot be overridden, so `super.getFinal()` and `this.getFinal()` are the same.
    @SideEffectsOnly("super.getFinal()")
    void passesSuperGetFinalToConstructor() {
      new Holder(super.getFinal());
    }

    @SideEffectsOnly("this.getFinal()")
    void passesSuperGetFinalToConstructorThisListed() {
      new Holder(super.getFinal());
    }

    @SideEffectsOnly("super.getFinal()")
    void passesThisGetFinalToConstructor() {
      new Holder(this.getFinal());
    }

    @SideEffectsOnly("super.getOverridable()")
    void passesSuperGetOverridableToConstructor() {
      new Holder(super.getOverridable());
    }

    // A subclass might override `getOverridable()`, so `this.getOverridable()` might return a
    // different object than `super.getOverridable()`.
    @SideEffectsOnly("this.getOverridable()")
    void passesSuperGetOverridableToConstructorThisListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      new Holder(super.getOverridable());
    }
  }
}
