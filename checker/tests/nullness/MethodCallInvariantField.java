// A method call retains what is known about a field whose declared type is @NonNull, unless the
// method might invalidate it.  Neither a method call nor a merge of stores establishes that the
// field
// is non-null, because the receiver of the field access might not be initialized.

import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class MethodCallInvariantField {

  static class Node {
    Object f = new Object();
  }

  static class Holder {
    @NonNull @UnknownInitialization Object g = new Object();
    @NonNull @UnknownInitialization Object x = new Object();
  }

  @SideEffectFree
  static void noSideEffects() {}

  static void impure() {}

  @SideEffectsOnly("#1.x")
  static void modifiesX(Holder h) {
    h.x = new Object();
  }

  void nonNullBranch(@UnknownInitialization Node a) {
    if (a.f != null) {
      noSideEffects();
      a.f.toString();
      impure();
      a.f.toString();
    }
  }

  void nullBranchSideEffectFree(@UnknownInitialization Node a) {
    if (a.f == null) {
      noSideEffects();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullBranchSideEffectsOnly(@UnknownInitialization Node a, Holder h) {
    if (a.f == null) {
      modifiesX(h);
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullBranchImpure(@UnknownInitialization Node a) {
    if (a.f == null) {
      impure();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullBranchImpureTwice(@UnknownInitialization Node a) {
    if (a.f == null) {
      impure();
      impure();
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  // Merging stores does not establish that the field is non-null, either.

  void nullBranchMerge(@UnknownInitialization Node a, boolean condition) {
    @Nullable String s = "a";
    if (a.f == null) {
      if (condition) {
        s = null;
      }
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullBranchLoop(@UnknownInitialization Node a, boolean condition) {
    @Nullable String s = "a";
    if (a.f == null) {
      while (condition) {
        s = null;
      }
      // :: error: (dereference.of.nullable)
      a.f.toString();
    }
  }

  void nullOnOneBranch(@UnknownInitialization Node a) {
    if (a.f == null) {
      impure();
    }
    // :: error: (dereference.of.nullable)
    a.f.toString();
  }

  void nullOnOtherBranch(@UnknownInitialization Node a) {
    if (a.f != null) {
      impure();
    }
    // :: error: (dereference.of.nullable)
    a.f.toString();
  }

  void nonNullOnBothBranches(@UnknownInitialization Node a, boolean condition) {
    @Nullable String s = "a";
    if (a.f != null) {
      if (condition) {
        s = null;
        impure();
      }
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
      noSideEffects();
      requireInitialized(h.g);
    }
  }

  void refinementSideEffectsOnly(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.g != null) {
      h.g = "initialized";
      modifiesX(h);
      requireInitialized(h.g);
    }
  }

  void refinementSideEffectsOnlyModified(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.x != null) {
      h.x = "initialized";
      modifiesX(h);
      // :: error: (argument)
      requireInitialized(h.x);
    }
  }

  void refinementImpure(Holder h) {
    // :: warning: [nulltest.redundant]
    if (h.g != null) {
      h.g = "initialized";
      impure();
      // :: error: (argument)
      requireInitialized(h.g);
    }
  }
}
