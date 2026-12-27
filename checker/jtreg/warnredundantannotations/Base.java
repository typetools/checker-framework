import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

public class Base {
  protected final List<Foo> foos = new ArrayList<>();

  public static Foo getFoo() {
    return new Foo();
  }

  public static StringReader getReader() {
    return new StringReader("");
  }
}
