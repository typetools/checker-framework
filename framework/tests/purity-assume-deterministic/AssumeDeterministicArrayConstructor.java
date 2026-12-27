// Under -AassumeDeterministic, an array constructor reference is deterministic, as a reference to
// any other constructor is.  The check of a method reference against its functional interface
// method and the check of a functional argument against a functional-interface parameter agree.

import java.util.function.IntFunction;
import org.checkerframework.dataflow.qual.Deterministic;

public class AssumeDeterministicArrayConstructor {

  interface DetArrayMaker {
    @Deterministic
    String[] make(int n);
  }

  @Deterministic
  static String[] detArrayCallee(IntFunction<String[]> generator) {
    return generator.apply(0);
  }

  void assignment() {
    DetArrayMaker m = String[]::new;
  }

  String[] argument() {
    return detArrayCallee(String[]::new);
  }
}
