import org.checkerframework.checker.regex.qual.Regex;

// An array initializer that boxes an element whose type is irrelevant to the Regex Checker.
public class ArrayInitializerBoxing {
  void box() {
    var os = new Object[] {"a", 1};
    @Regex Object o = os[0];
  }
}
