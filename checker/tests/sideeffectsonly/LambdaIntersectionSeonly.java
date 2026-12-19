// A lambda whose target is an intersection type can be called through the functional method of any
// bound, not only through the one that javac chooses as the lambda's descriptor.  So its body is
// checked against the `@SideEffectsOnly` annotation of each such method.

import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class LambdaIntersectionSeonly {

  static class Node {
    int value;
  }

  interface Wide {
    @SideEffectsOnly("#1")
    Object apply(Node a, Node b);
  }

  // `Narrow.apply` has the more specific return type, so it is the lambda's descriptor.
  interface Narrow {
    String apply(Node a, Node b);
  }

  Object modifiesFirst() {
    return (Wide & Narrow)
        (a, b) -> {
          a.value++;
          return "";
        };
  }

  Object modifiesSecond() {
    return (Wide & Narrow)
        (a, b) -> {
          // :: error: (purity.incorrect.sideeffectsonly)
          b.value++;
          return "";
        };
  }
}
