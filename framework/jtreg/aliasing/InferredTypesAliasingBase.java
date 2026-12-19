import java.util.ArrayList;
import java.util.List;
import org.checkerframework.common.aliasing.qual.Unique;

public class InferredTypesAliasingBase {
  @SuppressWarnings("return") // a new StringBuilder is not aliased
  public static @Unique StringBuilder create() {
    return new StringBuilder();
  }

  @SuppressWarnings({
    "type.argument", // JDK 22+ javac copies this @Unique to an inferred lambda parameter type
    "type.arguments.not.inferred" // the list is empty
  })
  public static List<@Unique StringBuilder> createList() {
    return new ArrayList<>();
  }
}
