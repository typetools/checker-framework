// The declared bound of a type parameter has a dependent type qualifier whose expression is an
// unqualified name.  In the ground type argument of a lambda's target type, the expression denotes
// the member of the class that declares the type parameter, even if the lambda is in another class.

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.KeyFor;

class GroundTargetDependentBoundLib {
  static final Map<String, Integer> myMap = new HashMap<>();

  interface ListConsumer<R extends List<@KeyFor("myMap") String>> {
    void accept(R r);
  }

  interface ListSupplier<R extends List<@KeyFor("myMap") String>> {
    R get();
  }

  @SuppressWarnings("type.argument") // the bound of the captured wildcard is not viewpoint-adapted
  static void consume(ListConsumer<?> c) {}

  @SuppressWarnings("type.argument") // the bound of the captured wildcard is not viewpoint-adapted
  static void supply(ListSupplier<?> s) {}
}

public class GroundTargetDependentBound {

  void implicitParameter() {
    GroundTargetDependentBoundLib.consume(list -> {
      list.size();
    });
  }

  void explicitParameter() {
    GroundTargetDependentBoundLib.consume(
        (List<@KeyFor("GroundTargetDependentBoundLib.myMap") String> list) -> {});
  }

  void returnedValue(
      List<@KeyFor("GroundTargetDependentBoundLib.myMap") String> keys, List<String> strings) {
    GroundTargetDependentBoundLib.supply(() -> keys);
    // :: error: [return]
    GroundTargetDependentBoundLib.supply(() -> strings);
  }
}
