import org.checkerframework.checker.signedness.qual.SignednessBottom;

// When an assignment widens a value, the "found" type in an error message is the widened type.
public class WideningFoundType {
  void assign(char c) {
    @SignednessBottom int i = c;
  }
}
