import java.util.ArrayList;
import java.util.List;

// Type argument inference in which an array type whose component type is raw is converted to an
// array of a parameterized type by unchecked conversion (JLS 18.2.2), as in `ArrayList[]` to
// `List<T>[]`.
@SuppressWarnings({"unchecked", "rawtypes"})
public class RawComponentArrayInference {
  static <T> T first(List<T>[] lists) {
    throw new RuntimeException();
  }

  static <T> List<T>[] same(List<T>[] lists) {
    return lists;
  }

  void use(ArrayList[] raw, ArrayList<String>[] parameterized) {
    Object o = first(raw);
    List[] l = same(raw);
    String s = first(parameterized);
  }
}
