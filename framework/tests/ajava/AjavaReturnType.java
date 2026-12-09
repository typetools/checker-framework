package ajavatest;

// The ajava file for this class writes `@Odd` on the return types of methods `toOdd` and
// `anonToOdd`, but not on their formal parameters.  Each `return` statement is an error only if
// the return type of the method declaration, as seen when checking the method body, includes the
// annotation from the ajava file.

public class AjavaReturnType {
  String toOdd(String s) {
    // :: error: (return)
    return s;
  }

  Object anon() {
    return new Object() {
      String anonToOdd(String s) {
        // :: error: (return)
        return s;
      }
    };
  }
}
