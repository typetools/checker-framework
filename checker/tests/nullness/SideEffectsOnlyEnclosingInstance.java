// At a call to a method whose `@SideEffectsOnly` annotation lists an enclosing instance, the method
// side-effects the enclosing instance of the receiver, not the receiver.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyEnclosingInstance {

  @Nullable Object f;
  @Nullable String s;
  @Nullable Object g;

  class Inner {
    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this")
    void clear() {
      f = null;
    }

    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this.f")
    void clearField() {
      f = null;
    }

    // `this` covers the enclosing instance, which is reached through `this`.
    @SideEffectsOnly("this")
    void clearThroughThis() {
      f = null;
    }

    void callOnThis() {
      f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }

    // `other` might be the enclosing instance of `this`.
    void callOnThisMightClearOther(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callOnThisMightClearOtherField(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clearField();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callThroughThisMightClearOther(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clearThroughThis();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    // When the receiver is `this`, only the refinements of objects that might be `this` or its
    // enclosing instances are discarded.  `nested` cannot be one of them.
    void callOnThisKeepsNested(Nested nested) {
      nested.g = new Object();
      clear();
      nested.g.toString();
      clearField();
      nested.g.toString();
      clearThroughThis();
      nested.g.toString();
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

  static void callThroughThisOnParameter(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    inner.clearThroughThis();
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1")
  static void clearArgument(Inner inner) {
    inner.clearThroughThis();
  }

  static void callWithArgument(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    clearArgument(inner);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirst(Inner... inners) {
    inners[0].clearThroughThis();
  }

  static void callWithVarargsElement(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    clearFirst(inner, outer.new Inner());
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirstRow(Inner[]... rows) {
    rows[0][0].clearThroughThis();
  }

  static void callWithNestedArray(
      SideEffectsOnlyEnclosingInstance outer, Inner[] row1, Inner[] row2) {
    outer.f = new Object();
    clearFirstRow(row1, row2);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1.inner")
  static void clearFieldValue(Nested nested) {
    nested.inner.clearThroughThis();
  }

  static void callWithFieldValue(SideEffectsOnlyEnclosingInstance outer, Nested nested) {
    outer.f = new Object();
    clearFieldValue(nested);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1.s")
  static void clearOtherFieldValue(Nested nested) {
    nested.s = null;
  }

  // The type of `nested.s` has no enclosing instance.
  static void callWithOtherFieldValue(SideEffectsOnlyEnclosingInstance outer, Nested nested) {
    outer.f = new Object();
    clearOtherFieldValue(nested);
    outer.f.toString();
  }

  @SideEffectsOnly("#1")
  static <T extends Inner> void clearTypeVariable(T value) {
    value.clearThroughThis();
  }

  static void callWithTypeVariable(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    clearTypeVariable(inner);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1")
  static <T extends Inner & Marker> void clearIntersection(T[] values) {
    values[0].clearThroughThis();
  }

  static <T extends Inner & Marker> void callWithIntersection(
      SideEffectsOnlyEnclosingInstance outer, T[] values) {
    outer.f = new Object();
    clearIntersection(values);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  interface Marker {}

  static class Nested {
    final Inner inner;

    @Nullable Object g;
    @Nullable String s;

    Nested(Inner inner) {
      this.inner = inner;
    }

    @SideEffectsOnly("this")
    void clearOwn() {
      g = null;
    }
  }

  // A static class has no enclosing instance.
  static void callOnStaticNested(SideEffectsOnlyEnclosingInstance outer, Nested nested) {
    outer.f = new Object();
    nested.clearOwn();
    outer.f.toString();
  }

  // The superclass of `InnerSubclass` is also its enclosing class.
  class InnerSubclass extends SideEffectsOnlyEnclosingInstance {
    // `super.s` is a field of `this`, not of the enclosing instance.
    @SideEffectsOnly("super.s")
    void clearSuperField() {
      super.s = null;
    }
  }

  static void callSuperField(SideEffectsOnlyEnclosingInstance outer, InnerSubclass inner) {
    inner.s = "";
    outer.g = new Object();
    inner.clearSuperField();
    outer.g.toString();
    // :: error: (dereference.of.nullable)
    inner.s.toString();
  }

  void callFromOuter(Inner inner) {
    f = new Object();
    inner.clear();
    // :: error: (dereference.of.nullable)
    f.toString();
  }
}
