// A constructor call discards the refinements that the constructor might invalidate, just as a
// method call does.

import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ConstructorSideEffects {

  static class Node {
    @Nullable Node next;
    @MonotonicNonNull Node monotonic;
    final @Nullable Node finalNext = null;

    @Pure
    @Nullable Node getNext() {
      return next;
    }
  }

  static class Clearer {
    Clearer(Node n) {
      n.next = null;
    }

    Clearer(Node n, boolean b) {
      n.next = null;
    }
  }

  static class NoSideEffects {
    @SideEffectFree
    NoSideEffects(Node n) {}
  }

  static class ClearsFirst {
    @SideEffectsOnly("#1")
    ClearsFirst(Node n1, Node n2) {
      n1.next = null;
    }
  }

  static class ModifiesOnlyItself {
    int f;

    @SideEffectsOnly("this")
    ModifiesOnlyItself() {
      f = 1;
    }
  }

  static class ModifiesFieldOfItself {
    Node node;

    // `this.node` is an object that existed before the constructor call.
    @SideEffectsOnly("this.node")
    ModifiesFieldOfItself(Node n) {
      node = n;
      node.next = null;
    }
  }

  static class Sets {
    @EnsuresNonNull("#1.next")
    Sets(Node n) {
      n.next = new Node();
    }

    @EnsuresNonNull("#1.next")
    Sets(Node n, boolean b) {
      n.next = new Node();
    }
  }

  class Inner {
    Inner() {
      field = null;
    }
  }

  @Nullable Object field;

  boolean impure() {
    return true;
  }

  @Pure
  static boolean pureTest(Node n) {
    return true;
  }

  void sideEffecting(Node n) {
    if (n.next != null) {
      new Clearer(n);
      // :: error: (dereference.of.nullable)
      n.next.toString();
    }
  }

  void sideEffectingPureCall(Node n) {
    if (n.getNext() != null) {
      new Clearer(n);
      // :: error: (dereference.of.nullable)
      n.getNext().toString();
    }
  }

  // The last argument is a boolean method call, after which the store has a then-store and an
  // else-store.
  void booleanLastArgument(Node n) {
    if (n.next != null) {
      new Clearer(n, pureTest(n));
      // :: error: (dereference.of.nullable)
      n.next.toString();
    }
  }

  void innerClass() {
    if (field != null) {
      new Inner();
      // :: error: (dereference.of.nullable)
      field.toString();
    }
  }

  void unmodifiable(Node n) {
    if (n.finalNext != null && n.monotonic != null) {
      new Clearer(n);
      n.finalNext.toString();
      n.monotonic.toString();
    }
  }

  void localVariable(@Nullable Object o, Node n) {
    if (o != null) {
      new Clearer(n);
      o.toString();
    }
  }

  void sideEffectFree(Node n) {
    if (n.next != null) {
      new NoSideEffects(n);
      n.next.toString();
    }
  }

  void sideEffectsOnly(Node n1, Node n2) {
    if (n1.next != null && n2.next != null) {
      new ClearsFirst(n1, n2);
      n2.next.toString();
      // :: error: (dereference.of.nullable)
      n1.next.toString();
    }
  }

  void sideEffectsOnlyThis() {
    if (field != null) {
      new ModifiesOnlyItself();
      field.toString();
    }
  }

  void sideEffectsOnlyFieldOfThis(Node n) {
    if (n.next != null) {
      new ModifiesFieldOfItself(n);
      // :: error: (dereference.of.nullable)
      n.next.toString();
    }
  }

  void postcondition(Node n) {
    new Sets(n);
    n.next.toString();
  }

  void postconditionBooleanLastArgument(Node n) {
    new Sets(n, impure());
    n.next.toString();
  }

  void anonymousClass(Node n) {
    if (n.next != null) {
      new Clearer(n) {};
      // :: error: (dereference.of.nullable)
      n.next.toString();
    }
  }

  void anonymousClassSideEffectFree(Node n) {
    if (n.next != null) {
      new NoSideEffects(n) {};
      n.next.toString();
    }
  }

  void anonymousClassInitializer(Node n) {
    if (n.next != null) {
      new NoSideEffects(n) {
        {
          n.next = null;
        }
      };
      // :: error: (dereference.of.nullable)
      n.next.toString();
    }
  }

  // The instance initializer runs after the superclass constructor, so it might invalidate the
  // superclass constructor's postcondition.
  void postconditionAnonymousClassInitializer(Node n) {
    new Sets(n) {
      {
        n.next = null;
      }
    };
    // :: error: (dereference.of.nullable)
    n.next.toString();
  }

  void postconditionAnonymousClassInitializerBooleanLastArgument(Node n) {
    new Sets(n, pureTest(n)) {
      {
        n.next = null;
      }
    };
    // :: error: (dereference.of.nullable)
    n.next.toString();
  }

  void postconditionAnonymousClass(Node n) {
    new Sets(n) {};
    n.next.toString();
  }

  void postconditionAnonymousClassBooleanLastArgument(Node n) {
    new Sets(n, pureTest(n)) {};
    n.next.toString();
  }

  @Nullable Object outerField;

  class ModifiesOuter {
    @SideEffectsOnly("ConstructorSideEffects.this")
    ModifiesOuter() {
      outerField = null;
    }
  }

  class InnerModifiesOnlyItself {
    int f;

    @SideEffectsOnly("InnerModifiesOnlyItself.this")
    InnerModifiesOnlyItself() {
      f = 1;
    }
  }

  void sideEffectsOnlyOuterThis() {
    if (outerField != null) {
      new InnerModifiesOnlyItself();
      outerField.toString();
      new ModifiesOuter();
      // :: error: (dereference.of.nullable)
      outerField.toString();
    }
  }
}
