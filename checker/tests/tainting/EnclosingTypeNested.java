// The validator checks the qualifier on the enclosing type of a parameterized inner class type,
// wherever that type appears: at the top level, as a type argument, or as the enclosing type of
// another type.

import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class EnclosingTypeNested {

  @Untainted static class Outer<T> {
    class Inner<U> {}

    class Middle<U> {
      class Innermost<V> {}
    }

    Inner<Integer> implicitField;

    List<Inner<Integer>> implicitEnclosingType(Inner<Integer> param) {
      Inner<Integer> local = new Inner<Integer>();
      Inner<Integer> diamond = new Inner<>();
      throw new Error();
    }
  }

  // :: error: [annotations.on.use]
  @Tainted Outer<String>.Inner<Integer> topLevel() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  void parameter(@Tainted Outer<String>.Inner<Integer> param) {}

  // :: error: [annotations.on.use]
  List<@Tainted Outer<String>.Inner<Integer>> typeArgument() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  List<@Tainted Outer<String>.Inner<Integer>>[] typeArgumentInArray() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  List<? extends List<@Tainted Outer<String>.Inner<Integer>>> typeArgumentInWildcardBound() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  @Tainted Outer<String>.Middle<Integer>.Innermost<Long> threeLevels() {
    throw new Error();
  }

  // :: error: [annotations.on.use]
  List<? extends @Tainted Outer<String>.Middle<Integer>.Innermost<Long>> threeLevelsInBound() {
    throw new Error();
  }

  List<@Untainted Outer<String>.Inner<Integer>>[] okTypeArgumentInArray() {
    throw new Error();
  }

  List<? extends @Untainted Outer<String>.Middle<Integer>.Innermost<Long>> okThreeLevels() {
    throw new Error();
  }

  void okInstanceCreation(@Untainted Outer<String> outer) {
    outer.new Inner<Integer>();
    outer.new Inner<>();
  }
}
