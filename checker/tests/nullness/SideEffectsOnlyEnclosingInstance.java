// At a call to a method whose `@SideEffectsOnly` annotation lists an enclosing instance, the method
// side-effects the enclosing instance of the receiver, not the receiver.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyEnclosingInstance {

  @Nullable Object f;

  class Inner {
    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this")
    void clear() {
      f = null;
    }

    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this.f")
    void clearField() {
      f = null;
    }

    void callOnThis() {
      f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }

    // When the receiver is `this`, only the refinements of `this` and its enclosing instances are
    // discarded.
    void callOnThisKeepsOther(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clear();
      other.f.toString();
    }
  }

  // The enclosing instance of the `Inner` part is `owner`, not that of this object.
  class OtherOwner extends Inner {
    final SideEffectsOnlyEnclosingInstance owner;

    OtherOwner(SideEffectsOnlyEnclosingInstance owner) {
      owner.super();
      this.owner = owner;
    }

    void callInherited(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callSuper(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      super.clear();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }
  }

  static void callOnParameter(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    inner.clear();
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  static void callOnParameterField(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    inner.clearField();
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  void callFromOuter(Inner inner) {
    f = new Object();
    inner.clear();
    // :: error: (dereference.of.nullable)
    f.toString();
  }
}
