// A lambda's body is checked against the `@SideEffectsOnly` annotation of every method through
// which a call can run the lambda, not only of the functional interface method that it implements.

import java.util.Collection;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class LambdaSideEffectsOnlyEveryMethod {

  interface Plain {
    void mutate(Collection<Integer> a, Collection<Integer> b);
  }

  interface Restricted {
    @SideEffectsOnly("#1")
    void mutate(Collection<Integer> a, Collection<Integer> b);
  }

  interface Both extends Plain, Restricted {}

  interface AlsoRestricted {
    @SideEffectsOnly("#1")
    void mutate(Collection<Integer> a, Collection<Integer> b);
  }

  void intersectionCasts() {
    // :: error: (purity.incorrect.sideeffectsonly)
    Object o1 = (Plain & Restricted) (a, b) -> b.add(1);
    // :: error: (purity.incorrect.sideeffectsonly)
    Object o2 = (Restricted & Plain) (a, b) -> b.add(1);
    Object o3 = (Plain & Restricted) (a, b) -> a.add(1);
    Object o4 = (Restricted & Plain) (a, b) -> a.add(1);
    // Two methods with the same annotation:  the error is reported once.
    // :: error: (purity.incorrect.sideeffectsonly)
    Object o5 = (Restricted & AlsoRestricted) (a, b) -> b.add(1);
  }

  void inheritedMethods() {
    // :: error: (purity.incorrect.sideeffectsonly)
    Both b1 = (a, b) -> b.add(1);
    Both b2 = (a, b) -> a.add(1);
  }
}
