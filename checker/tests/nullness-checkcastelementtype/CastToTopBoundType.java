import java.util.List;
import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// The primary qualifiers of each cast type equal the qualifier upper bounds of `List` (in both the
// nullness and the initialization hierarchies), but with -AcheckCastElementType the type arguments
// must still be checked.
public class CastToTopBoundType {
  @SuppressWarnings("unchecked")
  void nullableElements(Object nonNullObject) {
    @UnknownInitialization @Nullable List<@Nullable String> l =
        // :: warning: [cast.unsafe]
        (@UnknownInitialization @Nullable List<@Nullable String>) nonNullObject;
  }

  @SuppressWarnings("unchecked")
  void nonNullElements(@Nullable Object nullableObject) {
    @UnknownInitialization @Nullable List<@NonNull String> l =
        // :: warning: [cast.unsafe]
        (@UnknownInitialization @Nullable List<@NonNull String>) nullableObject;
  }

  void safeUpcast(@UnknownInitialization @Nullable List<@Nullable String> list) {
    @UnknownInitialization @Nullable List<@Nullable String> l =
        (@UnknownInitialization @Nullable List<@Nullable String>) list;
  }
}
