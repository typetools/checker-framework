// A `super.f` that a caller passes to a constructor is the same location as `this.f`, just as it is
// when the caller passes it to a method.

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
}
