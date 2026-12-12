import org.codehaus.commons.nullanalysis.NotNull;
import org.codehaus.commons.nullanalysis.Nullable;

/** Janino's nullness annotations are aliases for the Nullness Checker's annotations. */
public class JaninoNullness {

  @Nullable Object nullable;

  void use() {
    // A local variable's type defaults to @Nullable, so only the alias makes this an error.
    @NotNull Object nonNull = nullable;
    nullable.toString();
  }
}
