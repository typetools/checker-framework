import org.checkerframework.checker.regex.qual.Regex;

// An array initializer whose component type is irrelevant to the Regex Checker, but whose
// initializers' types are relevant.  The inferred component type does not depend on the order of
// the initializers.
public class ArrayInitializerIrrelevantComponent {
  void plainFirst(StringBuilder plain, @Regex StringBuilder regex) {
    var as = new Appendable[] {plain, regex};
    // :: error: [assignment]
    @Regex Appendable a = as[1];
  }

  void regexFirst(StringBuilder plain, @Regex StringBuilder regex) {
    var as = new Appendable[] {regex, plain};
    // :: error: [assignment]
    @Regex Appendable a = as[0];
  }
}
