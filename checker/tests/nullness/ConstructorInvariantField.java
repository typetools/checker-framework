// A constructor call retains what is known about a field whose declared type is @NonNull, unless
// the constructor might invalidate it.  Reassigning the variable through which the field is
// accessed discards what is known about the field, and a later call does not restore it.

import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ConstructorInvariantField {

  static class Node {
    Object f = new Object();
  }

  static class Holder {
    @NonNull @UnknownInitialization Object g = new Object();
    @NonNull @UnknownInitialization Object x = new Object();
  }

  static class NoSideEffects {
    @SideEffectFree
    NoSideEffects() {}
  }

  static class Impure {
    Impure() {}
  }

  static class ModifiesX {
    @SideEffectsOnly("#1.x")
    ModifiesX(Holder h) {
      h.x = new Object();
    }
  }

  void impure() {}

  void notReassigned(@UnknownInitialization Node a) {
    if (a.f != null) {
      new NoSideEffects();
      a.f.toString();
      new Impure();
      a.f.toString();
    }
  }

  // In the null branch, a constructor call does not establish that the field is non-null.

  void nullBranchSideEffectFree(@UnknownInitialization Node a) {
    if (a.f == null) {
      new NoSideEffects();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullBranchImpure(@UnknownInitialization Node a) {
    if (a.f == null) {
      new Impure();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullBranchImpureTwice(@UnknownInitialization Node a) {
    if (a.f == null) {
      new Impure();
      new Impure();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void reassigned(@UnknownInitialization Node a, @UnknownInitialization Node b) {
    if (a.f != null) {
      a = b;
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void reassignedSideEffectFree(@UnknownInitialization Node a, @UnknownInitialization Node b) {
    if (a.f != null) {
      a = b;
      new NoSideEffects();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void reassignedImpure(@UnknownInitialization Node a, @UnknownInitialization Node b) {
    if (a.f != null) {
      a = b;
      new Impure();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void reassignedMethodCall(@UnknownInitialization Node a, @UnknownInitialization Node b) {
    if (a.f != null) {
      a = b;
      impure();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void reassignedMerge(
      @UnknownInitialization Node a, @UnknownInitialization Node b, boolean condition) {
    if (a.f != null) {
      a = b;
      if (condition) {
        impure();
      }
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  static void requireInitialized(Object o) {}

  // In the methods below, the null test makes the store track the field as one whose declared type
  // is @NonNull, and the assignment refines the field's type to @Initialized.

  void refinementSideEffectFree(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.g != null) {
      h.g = "initialized";
      new NoSideEffects();
      requireInitialized(h.g);
    }
  }

  void refinementSideEffectsOnly(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.g != null) {
      h.g = "initialized";
      new ModifiesX(h);
      requireInitialized(h.g);
    }
  }

  void refinementSideEffectsOnlyModified(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.x != null) {
      h.x = "initialized";
      new ModifiesX(h);
      // :: error: (argument)
      requireInitialized(h.x);
    }
  }

  void refinementImpure(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.g != null) {
      h.g = "initialized";
      new Impure();
      // :: error: (argument)
      requireInitialized(h.g);
    }
  }
}
