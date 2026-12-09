import org.checkerframework.checker.regex.qual.Regex;

// An array initializer that boxes an element whose type is irrelevant to the Regex Checker.
public class ArrayInitializerBoxing {
  void box() {
    var os = new Object[] {"a", 1};
    @Regex Object o = os[0];
  }

  // The inferred component type does not depend on the order of the initializers.
  void boxFirst() {
    var os = new Object[] {1, "a"};
    @Regex Object o = os[1];
  }
}
