// A lambda's body is checked against the `@SideEffectsOnly` annotation of every method through
// which a call can run the lambda, not only that of the functional interface method that it
// implements:  a method that the functional interface inherits from another superinterface, and a
// method of another bound of an intersection target type.

import java.io.Serializable;
import java.util.List;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class LambdaSideEffectsOnlyEveryMethod {

  interface Unannotated {
    void add(List<String> lst);
  }

  interface Annotated {
    @SideEffectsOnly("#1")
    void add(List<String> lst);
  }

  // `Both` inherits `Unannotated.add` and `Annotated.add`.  A call through `Annotated.add` runs
  // the lambda, so the lambda may side-effect only its parameter.
  interface Both extends Unannotated, Annotated {}

  void inheritedModifiesItsParameter() {
    Both b = lst -> lst.add("x");
  }

  void inheritedModifiesAnotherList(List<String> other) {
    // :: error: (purity.incorrect.sideeffectsonly)
    Both b = lst -> other.add("x");
  }

  void intersectionModifiesItsParameter() {
    Object o = (Unannotated & Annotated) lst -> lst.add("x");
  }

  void intersectionModifiesAnotherList(List<String> other) {
    // :: error: (purity.incorrect.sideeffectsonly)
    Object o = (Unannotated & Annotated) lst -> other.add("x");
  }

  void intersectionOtherOrder(List<String> other) {
    // :: error: (purity.incorrect.sideeffectsonly)
    Object o = (Annotated & Unannotated) lst -> other.add("x");
  }

  void intersectionWithMarker(List<String> other) {
    // :: error: (purity.incorrect.sideeffectsonly)
    Object o = (Serializable & Unannotated & Annotated) lst -> other.add("x");
  }
}
