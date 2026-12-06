package org.checkerframework.checker.resourceleak;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.NavigableSet;
import java.util.Set;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import org.checkerframework.checker.collectionownership.CollectionOwnershipChecker;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsChecker;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsVisitor;
import org.checkerframework.framework.source.AggregateChecker;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.source.SupportedOptions;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The entry point for the Resource Leak Checker. This checker only counts the number of {@link
 * org.checkerframework.checker.mustcall.qual.MustCall} annotations. This checker calls the {@link
 * CollectionOwnershipChecker} as a direct subchecker, which then in turn calls the {@link
 * RLCCalledMethodsChecker} as a subchecker, which calls the {@link MustCallChecker} as a
 * subchecker. Afterwards, the {@link CollectionOwnershipChecker} runs the consistency analyzer,
 * which traverses the cfg to check whether all MustCall obligations are fulfilled.
 *
 * <p>The checker hierarchy is: this "empty" RLC &rarr; CollectionOwnershipChecker &rarr;
 * RLCCalledMethodsChecker &rarr; MustCallChecker.
 *
 * <p>The subchecker hierarchy is a line graph (instead of siblings), since we want them to operate
 * on the same CFG (so we can get a CalledMethods, MustCall, and CollectionOwnership store for a
 * given CFG block), which only works if they are in a linear subchecker hierarchy.
 */
@SupportedOptions({
  "permitStaticOwning",
  "permitInitializationLeak",
  ResourceLeakChecker.COUNT_MUST_CALL,
  MustCallChecker.IGNORED_EXCEPTIONS,
  MustCallChecker.NO_CREATES_MUSTCALLFOR,
  MustCallChecker.NO_LIGHTWEIGHT_OWNERSHIP,
  MustCallChecker.NO_RESOURCE_ALIASES,
  ResourceLeakChecker.ENABLE_WPI_FOR_RLC,
  ResourceLeakChecker.ENABLE_RETURNS_RECEIVER
})
public class ResourceLeakChecker extends AggregateChecker {

  /** Creates a ResourceLeakChecker. */
  public ResourceLeakChecker() {}

  /**
   * Command-line option for counting how many must-call obligations were checked by the Resource
   * Leak Checker, and emitting the number after processing all files. Used for generating tables
   * for a research paper. Not of interest to most users.
   *
   * <p>A must-call obligation is counted if the checker tracks it and the static type of the
   * expression that holds the obligation when it is created is a JDK class. That expression is one
   * of the following:
   *
   * <ul>
   *   <li>an invocation whose result has a must-call obligation, other than an invocation of a
   *       method that returns its receiver ({@code @This}), which creates no counted obligation,
   *   <li>an owning formal parameter whose declared type has a must-call obligation,
   *   <li>a must-call-alias formal parameter, whatever its declared type,
   *   <li>an owning field whose declared type has a must-call obligation, other than a static final
   *       field and, under the {@code -ApermitStaticOwning} command-line option, a static field, or
   *   <li>the target of an invocation of a {@code CreatesMustCallFor} method, if the target is a
   *       non-owning local variable or formal parameter that already has a tracked obligation and
   *       is not a target of the enclosing method's {@code CreatesMustCallFor} annotation.
   * </ul>
   *
   * <p>Such an obligation is <em>found</em>; the first number that the checker emits is the number
   * of found obligations. A found obligation is <em>verified</em> unless the checker fails to
   * verify it; the second number is the number of verified obligations.
   *
   * <p>The class of the run-time object is not considered. For example, {@code Closeable c = new
   * MyCloseable();} creates no counted obligation, because the type of {@code new MyCloseable()} is
   * not a JDK class. By contrast, the formal parameter of {@code void m(@Owning Closeable c)} has a
   * counted obligation, even if every caller passes a {@code MyCloseable}.
   *
   * <p>A wrapper, such as {@code new BufferedInputStream(in)}, shares the obligation of the object
   * that it wraps. The wrapper is counted only if the obligation of the wrapped object is not
   * counted on some path to the wrapper. A wrapper of an object that the checker does not track,
   * such as a field or an object without a must-call obligation, is not counted, because the
   * checker does not track the wrapper either. For example, {@code new BufferedReader(new
   * InputStreamReader(System.in))} creates no counted obligation. An invocation of a {@code
   * CreatesMustCallFor} method whose target is an owning field, an owning formal parameter, {@code
   * this}, or a target of the enclosing method's {@code CreatesMustCallFor} annotation creates no
   * counted obligation. An obligation that the checker fails to verify is not counted as verified,
   * even if the checker does not report the failure (for example, because a warning is suppressed,
   * or because the {@code -AskipUses} or {@code -AonlyUses} command-line option makes the checker
   * skip the code at which it would report the failure).
   *
   * <p>The checker counts each owning field declaration once, however many resources the program
   * stores in the field. Storing a resource in an owning field verifies the obligation of the
   * resource, which the checker counts where the program creates the resource or passes it as a
   * formal parameter. The destructor of the field's class verifies the obligation of the field; the
   * obligation fails if the destructor, or a method that it calls, does not fulfill a postcondition
   * about the field or about a formal parameter that can hold the field. The postcondition can be
   * one that the method declares or one that the method inherits from a method that it overrides,
   * and a call can dispatch to any override of the method that it calls. The obligation also fails
   * if the checker reports an error at an assignment to the field: an assignment that overwrites a
   * resource whose must-call methods might not have been called, an assignment in an initializer
   * block, or an assignment in a method that lacks a {@code CreatesMustCallFor} annotation for the
   * field's receiver or has one for a different target. For example, {@code C(@Owning Socket s) {
   * this.s = s; }} has 2 obligations: one for the parameter and one for the field. The checker does
   * not count the static owning fields that the list above excludes, because it does not require
   * that any method releases the resource in such a field.
   */
  public static final String COUNT_MUST_CALL = "countMustCall";

  /**
   * Ordinarily, when the -Ainfer flag is used, whole-program inference is run for every checker and
   * sub-checker. However, the Resource Leak Checker is different. The -Ainfer flag enables the
   * RLC's own (non-WPI) inference mechanism ({@link MustCallInference}). To use WPI in addition to
   * this mechanism for its sub-checkers, use the -AenableWpiForRlc flag, which is intended only for
   * testing and experiments.
   */
  public static final String ENABLE_WPI_FOR_RLC = "enableWpiForRlc";

  /**
   * The Returns Receiver Checker is disabled by default for the Resource Leak Checker, as it adds
   * significant overhead and typically provides little benefit. To enable it, use the
   * -AenableReturnsReceiverForRlc flag.
   */
  public static final String ENABLE_RETURNS_RECEIVER = "enableReturnsReceiverForRlc";

  /**
   * The keys of the must-call obligations that were found. Populated only if the {@link
   * #COUNT_MUST_CALL} command-line option was supplied. See {@link #countFoundObligation}.
   */
  private final Set<Object> foundObligations = new HashSet<>();

  /**
   * The keys of the must-call obligations that the checker failed to verify. Populated only if the
   * {@link #COUNT_MUST_CALL} command-line option was supplied. A key in this set but not in {@link
   * #foundObligations} is ignored.
   */
  private final Set<Object> failedObligations = new HashSet<>();

  @Override
  protected Set<Class<? extends SourceChecker>> getSupportedCheckers() {
    Set<Class<? extends SourceChecker>> checkers = new LinkedHashSet<>(1);
    checkers.add(CollectionOwnershipChecker.class);

    return checkers;
  }

  /**
   * Record that the checker found the must-call obligation that {@code key} identifies, if the
   * {@link #COUNT_MUST_CALL} command-line option was supplied and {@code type} is a JDK class.
   * Recording the same key again has no effect.
   *
   * @param key an object that identifies a must-call obligation, such as the element of an owning
   *     field or of an owning formal parameter. Keys are compared with {@code equals}.
   * @param type the static type of the expression that holds the obligation when it is created
   * @return {@code key} if the option was supplied and {@code type} is a JDK class (even if {@code
   *     key} was already recorded), or null otherwise
   */
  public @Nullable Object countFoundObligation(Object key, TypeMirror type) {
    if (!hasOption(COUNT_MUST_CALL)) {
      return null;
    }
    // Only count classes in the JDK, since that's what the paper reported.  The erasure of a type
    // variable is the erasure of its upper bound.
    TypeElement typeElement = TypesUtils.getTypeElement(getTypeUtils().erasure(type));
    if (typeElement == null || !isJdkClass(typeElement.getQualifiedName().toString())) {
      return null;
    }
    foundObligations.add(key);
    return key;
  }

  /**
   * Record that the checker failed to verify the must-call obligation that {@code key} identifies.
   * The failure is counted only if {@link #countFoundObligation} records the same key, before or
   * after this call. Recording the same key again has no effect.
   *
   * @param key an object that identifies a must-call obligation, as for {@link
   *     #countFoundObligation}, or null to do nothing
   */
  public void countFailedObligation(@Nullable Object key) {
    if (key != null && hasOption(COUNT_MUST_CALL)) {
      failedObligations.add(key);
    }
  }

  /**
   * Return true if the given class is a java* class. This is a heuristic for whether the class was
   * defined in the JDK.
   *
   * @param qualifiedName a fully qualified name of a class
   * @return true if the class's fully-qualified name starts with "java", indicating that it is from
   *     a java.* or javax.* package (probably)
   */
  private static boolean isJdkClass(String qualifiedName) {
    return qualifiedName.startsWith("java");
  }

  @Override
  public void typeProcessingOver() {
    if (hasOption(COUNT_MUST_CALL)) {
      // The subchecker counts a failed postcondition about an owning field only after it has
      // processed every class, because a destructor can call a method of a class that it has not
      // yet processed.
      RLCCalledMethodsChecker cmChecker = getSubchecker(RLCCalledMethodsChecker.class);
      if (cmChecker != null
          && cmChecker.getVisitor() instanceof RLCCalledMethodsVisitor cmVisitor) {
        cmVisitor.countFailedFieldPostconditions();
      }
      int numFailed = 0;
      for (Object key : failedObligations) {
        if (foundObligations.contains(key)) {
          numFailed++;
        }
      }
      message(
          Diagnostic.Kind.WARNING, "Found %d must call obligation(s).%n", foundObligations.size());
      message(
          Diagnostic.Kind.WARNING,
          "Successfully verified %d must call obligation(s).%n",
          foundObligations.size() - numFailed);
    }
    super.typeProcessingOver();
  }

  @Override
  public NavigableSet<String> getSuppressWarningsPrefixes() {
    NavigableSet<String> result = super.getSuppressWarningsPrefixes();
    result.add("builder");
    return result;
  }
}
