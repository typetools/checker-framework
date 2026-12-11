// A `@SideEffectsOnly` expression `#n` permits effects on the caller's argument.  If the method
// reassigns parameter `n`, then a write through the parameter might modify another object, so the
// parameter must be effectively final.

import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ReassignedParameterSeonly {

  static class Node {
    int value;
    Node next;
  }

  static final Node SHARED = new Node();

  @SideEffectsOnly("#1")
  // :: error: (purity.reassigned.sideeffectsonly)
  static void edit(Node p) {
    p = SHARED;
    p.value++;
  }

  @SideEffectsOnly("#1")
  static void editArgument(Node p) {
    p.value++;
  }

  @SideEffectsOnly("#1")
  // The second parameter is reassigned, but the annotation does not name it.
  static void reassignOther(Node p, Node q) {
    q = p;
    p.value++;
  }

  interface Editor {
    @SideEffectsOnly("#1")
    void apply(Node n);
  }

  void references() {
    Editor e1 = ReassignedParameterSeonly::editArgument;
    // The error about `edit` is reported at its declaration.
    Editor e2 = ReassignedParameterSeonly::edit;
  }

  @SideEffectsOnly("#1.next")
  // :: error: (purity.reassigned.sideeffectsonly)
  static void editNext(Node p) {
    p = SHARED;
    p.next.value++;
  }

  // A native method has no body, so it cannot reassign its parameter.
  @SideEffectsOnly("#1")
  static native void editNative(Node p);

  static class Super {
    @SideEffectsOnly("#1")
    void mutate(Node p) {
      p.value++;
    }
  }

  static class InheritsAnnotation extends Super {
    // This method inherits `@SideEffectsOnly("#1")`, in which `#1` denotes `q`.
    @Override
    // :: error: (purity.reassigned.sideeffectsonly)
    void mutate(Node q) {
      q = SHARED;
      q.value++;
    }
  }

  static class InheritsAnnotationNoReassignment extends Super {
    @Override
    void mutate(Node q) {
      q.value++;
    }
  }

  interface Edit {
    @SideEffectsOnly("#1")
    void edit(Node p);
  }

  static void lambdas() {
    Edit reassigns =
        // :: error: (purity.reassigned.sideeffectsonly)
        p -> {
          p = SHARED;
          p.value++;
        };
    Edit doesNotReassign =
        p -> {
          p.value++;
        };
  }
}
