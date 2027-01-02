package org.checkerframework.checker.resourceleak;

import com.google.common.base.Preconditions;
import com.google.common.collect.FluentIterable;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.BreakTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ContinueTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.tree.JCTree;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.calledmethods.qual.CalledMethods;
import org.checkerframework.checker.mustcall.CreatesMustCallForToJavaExpression;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.mustcall.qual.MustCall;
import org.checkerframework.checker.mustcall.qual.MustCallAlias;
import org.checkerframework.checker.mustcall.qual.NotOwning;
import org.checkerframework.checker.mustcall.qual.Owning;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnalysis;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsVisitor;
import org.checkerframework.common.accumulation.AccumulationStore;
import org.checkerframework.common.accumulation.AccumulationValue;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.UnderlyingAST.Kind;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.Block.BlockType;
import org.checkerframework.dataflow.cfg.block.ConditionalBlock;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.node.ReturnNode;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ViewpointAdaptJavaExpression;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.MapsP;

/**
 * An analyzer that checks consistency of {@link MustCall} and {@link CalledMethods} types, thereby
 * detecting resource leaks. For any expression <em>e</em> the analyzer ensures that when <em>e</em>
 * goes out of scope, there exists a resource alias <em>r</em> of <em>e</em> (which might be
 * <em>e</em> itself) such that the must-call methods of <em>r</em> (i.e., the values of
 * <em>r</em>'s MustCall type) are contained in the value of <em>r</em>'s CalledMethods type. For
 * any <em>e</em> for which this property does not hold, the analyzer reports a {@code
 * "required.method.not.called"} error, indicating a possible resource leak.
 *
 * <p>Mechanically, the analysis does two tasks.
 *
 * <ul>
 *   <li>Tracks must-aliases, implemented via a dataflow analysis. Each dataflow fact is a set of
 *       resource-aliases that refer to the same resource. Furthermore, that resource is owned. No
 *       dataflow facts are maintained for a non-owned resource.
 *   <li>When the last resource alias in a resource-alias set goes out of scope, it checks their
 *       must-call and called-methods types. The analysis does not track must-call or called-methods
 *       types, but queries other checkers to obtain them.
 * </ul>
 *
 * <p>Class {@link Obligation} represents a single such dataflow fact. Abstractly, each dataflow
 * fact is a pair: a set of resource aliases to some resource, and the must-call obligations of that
 * resource (i.e., the list of must-call methods that need to be called on one of the resource
 * aliases). Concretely, the Must Call Checker is responsible for tracking the latter - an
 * expression's must-call type indicates which methods must be called - so this dataflow analysis
 * only actually tracks the sets of resource aliases.
 *
 * <p>The dataflow algorithm adds, modifies, or removes dataflow facts when certain code patterns
 * are encountered, to account for ownership transfer. Here are non-exhaustive examples:
 *
 * <ul>
 *   <li>A new fact is added to the tracked set when a constructor or a method with an owning return
 *       is invoked.
 *   <li>A fact is modified when an expression with a tracked Obligation is the RHS of a
 *       (pseudo-)assignment. The LHS is added to the existing resource alias set.
 *   <li>A fact can be removed when a member of a resource-alias set is assigned to an owning field
 *       or passed to a method in a parameter location that is annotated as {@code @Owning}.
 * </ul>
 *
 * <p>The dataflow analysis for these Obligations is conservative in that it guarantees that for
 * every resource which actually does have a must-call obligation, at least one Obligation will
 * exist. However, it does not guarantee the opposite: Obligations might also exist for resources
 * without a must-call obligation (or for non-resources) as a result of analysis imprecision. That
 * is, the set of Obligations tracked by the analysis over-approximates the actual set of resources
 * in the analyzed program with must-call obligations.
 *
 * <p>Throughout, this class uses the temporary-variable facilities provided by the Must Call and
 * Resource Leak type factories both to emulate a three-address-form IR (simplifying some analysis
 * logic) and to permit expressions to have their types refined in their respective checkers'
 * stores. These temporary variables can be members of resource-alias sets. Without temporary
 * variables, the checker wouldn't be able to verify code such as {@code new Socket(host,
 * port).close()}, which would cause false positives. Temporaries are created for {@code new}
 * expressions, method calls (for the return value), and ternary expressions. Other types of
 * expressions might be supported in the future.
 */
public class MustCallConsistencyAnalyzer {

  /** True if errors related to static owning fields should be suppressed. */
  private final boolean permitStaticOwning;

  /** True if errors related to field initialization should be suppressed. */
  private final boolean permitInitializationLeak;

  /**
   * Aliases about which the checker has already reported a resource leak, to avoid duplicate
   * reports.
   */
  private final Set<ResourceAlias> reportedErrorAliases = new HashSet<>();

  /**
   * Trees at which the checker has already reported a {@code mustcallalias.out.of.scope} error, to
   * avoid duplicate reports when the analysis processes the same exit more than once (for example,
   * after a state gains count keys and is requeued).
   */
  private final Set<Tree> reportedMustCallAliasOutOfScopeTrees = new HashSet<>();

  /**
   * The type factory for the Resource Leak Checker, which is used to get called methods types and
   * to access the Must Call Checker.
   */
  private final RLCCalledMethodsAnnotatedTypeFactory cmAtf;

  /**
   * A cache for the result of calling {@code RLCCalledMethodsAnnotatedTypeFactory.getStoreAfter()}
   * on a node. The cache prevents repeatedly computing least upper bounds on stores.
   */
  private final IdentityHashMap<Node, AccumulationStore> cmStoreAfter = new IdentityHashMap<>();

  /**
   * A cache for the result of calling {@code MustCallAnnotatedTypeFactory.getStoreAfter()} on a
   * node. The cache prevents repeatedly computing least upper bounds on stores.
   */
  private final IdentityHashMap<Node, CFStore> mcStoreAfter = new IdentityHashMap<>();

  /** The Resource Leak Checker, used to issue errors. */
  private final ResourceLeakChecker checker;

  /** True if -AnoLightweightOwnership was passed on the command line. */
  private final boolean noLightweightOwnership;

  /** True if -AcountMustCall was passed on the command line. */
  private final boolean countMustCall;

  /** A description for how a method might exit. */
  public enum MethodExitKind {

    /** The method exits normally by returning. */
    NORMAL_RETURN,

    /** The method exits by throwing an exception. */
    EXCEPTIONAL_EXIT;

    /** An immutable set containing only {@link #NORMAL_RETURN}. */
    public static final Set<MethodExitKind> ONLY_NORMAL_RETURN =
        Collections.singleton(NORMAL_RETURN);

    /** An immutable set containing all possible ways for a method to exit. */
    public static final Set<MethodExitKind> ALL =
        ImmutableSet.copyOf(EnumSet.allOf(MethodExitKind.class));
  }

  /**
   * An Obligation is a dataflow fact: a set of resource aliases and when those resources need to be
   * cleaned up. Abstractly, each Obligation represents a resource for which the analyzed program
   * might have a must-call obligation. Each Obligation is a pair of a set of resource aliases and
   * their must-call obligation. Must-call obligations are tracked by the {@link MustCallChecker}
   * and are accessed by looking up the type(s) in its type system of the resource aliases contained
   * in each {@code Obligation} using {@link
   * #getMustCallMethods(RLCCalledMethodsAnnotatedTypeFactory, CFStore)}.
   *
   * <p>An Obligation might not matter on all paths out of a method. For instance, after a
   * constructor assigns a resource to an {@link Owning} field, the resource only needs to be closed
   * if the constructor throws an exception. If the constructor exits normally then the obligation
   * is satisfied because the field is now responsible for its must-call obligations. See {@link
   * #whenToEnforce}, which defines when the Obligation needs to be enforced.
   *
   * <p>There is no guarantee that a given Obligation represents a resource with a real must-call
   * obligation. When the analysis can conclude that a given Obligation certainly does not represent
   * a real resource with a real must-call obligation (such as if the only resource alias is
   * certainly a null pointer, or if the must-call obligation is the empty set), the analysis can
   * discard the Obligation.
   */
  /*package-private*/ static class Obligation {

    /**
     * The set of resource aliases through which a must-call obligation can be satisfied. Calling
     * the required method(s) in the must-call obligation through any of them satisfies the
     * must-call obligation: that is, if the called-methods type of any alias contains the required
     * method(s), then the must-call obligation is satisfied. See {@link #getMustCallMethods}.
     *
     * <p>{@code Obligation} is deeply immutable. If some code were to accidentally mutate a {@code
     * resourceAliases} set it could be really nasty to debug, so this set is always immutable.
     */
    public final ImmutableSet<ResourceAlias> resourceAliases;

    /**
     * The ways a method can exit along which this Obligation has to be enforced. For example, this
     * will usually be {@link MethodExitKind#ALL}, indicating that this Obligation has to be
     * enforced no matter how the method exits. It can also be a smaller set indicating that the
     * Obligation only has to be enforced on certain exit conditions.
     *
     * <p>If this set is empty then the Obligation can be dropped as it never needs to be enforced.
     */
    public final ImmutableSet<MethodExitKind> whenToEnforce;

    /**
     * The keys under which -AcountMustCall counted this Obligation as found, on the paths that
     * reach this analysis state. A key is an object that identifies a found must-call obligation:
     * the element of the temporary variable for the invocation that creates the obligation (such as
     * the temporary variable for {@code new FileInputStream(name)}), the element of an owning or
     * must-call-alias formal parameter, or a {@link CreatesMustCallForKey} for an invocation of a
     * {@code CreatesMustCallFor} method. Contains {@link CountMarker#UNCOUNTED} if the Obligation
     * is not counted on some such path. See {@link ResourceLeakChecker#countFoundObligation}.
     * Derived Obligations retain these keys, and equal Obligations combine their keys when they
     * meet in a set of Obligations or in equal analysis states.
     *
     * <p>The keys are used only for statistics and are not part of {@link #equals} or {@link
     * #hashCode}.
     */
    public final ImmutableSet<Object> countKeys;

    /**
     * Create an Obligation from a set of resource aliases. -AcountMustCall does not count it.
     *
     * @param resourceAliases a set of resource aliases
     * @param whenToEnforce when this Obligation should be enforced
     */
    public Obligation(Set<ResourceAlias> resourceAliases, Set<MethodExitKind> whenToEnforce) {
      this(resourceAliases, whenToEnforce, NOT_COUNTED);
    }

    /**
     * Create an Obligation from a set of resource aliases.
     *
     * @param resourceAliases a set of resource aliases
     * @param whenToEnforce when this Obligation should be enforced
     * @param countKeys the keys under which -AcountMustCall counted the Obligation as found
     */
    public Obligation(
        Set<ResourceAlias> resourceAliases,
        Set<MethodExitKind> whenToEnforce,
        ImmutableSet<Object> countKeys) {
      this.resourceAliases = ImmutableSet.copyOf(resourceAliases);
      this.whenToEnforce = ImmutableSet.copyOf(whenToEnforce);
      this.countKeys = countKeys;
    }

    /**
     * Return the Obligation that combines this Obligation's count keys with the count keys of the
     * given Obligation.
     *
     * @param other an Obligation with the same resource aliases and enforcement exit kinds
     * @return an Obligation with the combined count keys
     */
    public Obligation combineCountKeys(Obligation other) {
      if (this.countKeys.containsAll(other.countKeys)) {
        return this;
      }
      ImmutableSet<Object> keys =
          ImmutableSet.<Object>builder().addAll(this.countKeys).addAll(other.countKeys).build();
      return new Obligation(this.resourceAliases, this.whenToEnforce, keys);
    }

    /**
     * Returns the resource alias in this Obligation's resource alias set corresponding to {@code
     * localVariableNode} if one is present. Otherwise, returns null.
     *
     * @param localVariableNode a local variable
     * @return the resource alias corresponding to {@code localVariableNode} if one is present;
     *     otherwise, null
     */
    private @Nullable ResourceAlias getResourceAlias(LocalVariableNode localVariableNode) {
      Element element = localVariableNode.getElement();
      for (ResourceAlias alias : resourceAliases) {
        if (alias.reference instanceof LocalVariable && alias.element.equals(element)) {
          return alias;
        }
      }
      return null;
    }

    /**
     * Returns the resource alias in this Obligation's resource alias set corresponding to {@code
     * expression} if one is present. Otherwise, returns null.
     *
     * @param expression a Java expression
     * @return the resource alias corresponding to {@code expression} if one is present; otherwise,
     *     null
     */
    private @Nullable ResourceAlias getResourceAlias(JavaExpression expression) {
      for (ResourceAlias alias : resourceAliases) {
        if (alias.reference.equals(expression)) {
          return alias;
        }
      }
      return null;
    }

    /**
     * Returns true if this contains a resource alias corresponding to {@code localVariableNode},
     * meaning that calling the required methods on {@code localVariableNode} is sufficient to
     * satisfy the must-call obligation this object represents.
     *
     * @param localVariableNode a local variable node
     * @return true if a resource alias corresponding to {@code localVariableNode} is present
     */
    private boolean canBeSatisfiedThrough(LocalVariableNode localVariableNode) {
      return getResourceAlias(localVariableNode) != null;
    }

    /**
     * Does this Obligation contain any resource aliases that were derived from {@link
     * MustCallAlias} parameters?
     *
     * @return the logical or of the {@link ResourceAlias#derivedFromMustCallAliasParam} fields of
     *     this Obligation's resource aliases
     */
    public boolean derivedFromMustCallAlias() {
      for (ResourceAlias ra : resourceAliases) {
        if (ra.derivedFromMustCallAliasParam) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns the must-call methods (i.e., the list of methods that must be called to satisfy the
     * must-call obligation) of each resource alias represented by this Obligation.
     *
     * <p>The must-call methods of a resource alias that has a value in the store come from that
     * value, or from the alias's declaration (see {@link #getMustCallValue}).
     *
     * <p>A resource alias that has no value in the store gets the must-call methods of the
     * resource, which is the union of the must-call methods of the resource aliases that have a
     * value in the store. For example, the store has no value for a resource alias that is
     * unassigned on some path to the store's program point, such as a variable that is assigned the
     * result of a {@code @MustCallAlias} method that might throw an exception. The declared type of
     * such a resource alias might be {@code @MustCall({})}, as for a variable of type {@code
     * Iterator}; using that type would make the obligation trivially satisfied. If no resource
     * alias has a value in the store, then each one gets the must-call methods of its declaration.
     *
     * @param rlAtf a Resource Leak Annotated Type Factory
     * @param mcStore a CFStore produced by the MustCall checker's dataflow analysis, or null. If
     *     this is null, then each resource alias gets the must-call methods of its declaration.
     * @return a map from each resource alias of this to the list of method names that must be
     *     called through that resource alias to satisfy the must-call obligation; or null if the
     *     must-call obligation is unsatisfiable (i.e., the must-call type that some resource alias
     *     of this gets is not a {@code @MustCall} type, such as MustCallUnknown)
     */
    public @Nullable Map<ResourceAlias, List<String>> getMustCallMethods(
        RLCCalledMethodsAnnotatedTypeFactory rlAtf, @Nullable CFStore mcStore) {
      MustCallAnnotatedTypeFactory mustCallAnnotatedTypeFactory =
          rlAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);
      // A LinkedHashMap, so that the union below is deterministic.
      Map<ResourceAlias, List<String>> result = new LinkedHashMap<>(this.resourceAliases.size());

      for (ResourceAlias alias : this.resourceAliases) {
        if (mcStore == null || mcStore.getValue(alias.reference) != null) {
          List<String> mustCallMethods =
              getMustCallMethodsOfAlias(alias, mcStore, mustCallAnnotatedTypeFactory, rlAtf);
          if (mustCallMethods == null) {
            return null;
          }
          result.put(alias, mustCallMethods);
        }
      }

      if (result.isEmpty()) {
        // No resource alias has a value in the store, so use the declarations.
        for (ResourceAlias alias : this.resourceAliases) {
          List<String> mustCallMethods =
              getMustCallMethodsOfAlias(alias, mcStore, mustCallAnnotatedTypeFactory, rlAtf);
          if (mustCallMethods == null) {
            return null;
          }
          result.put(alias, mustCallMethods);
        }
        return result;
      }

      if (result.size() < this.resourceAliases.size()) {
        // At least one alias has a store value, and at least one does not.
        Set<String> resourceMustCallMethods = new LinkedHashSet<>();
        for (List<String> mustCallMethods : result.values()) {
          resourceMustCallMethods.addAll(mustCallMethods);
        }
        List<String> resourceMustCallMethodsList = new ArrayList<>(resourceMustCallMethods);
        for (ResourceAlias alias : this.resourceAliases) {
          result.putIfAbsent(alias, resourceMustCallMethodsList);
        }
      }
      return result;
    }

    /**
     * Returns the must-call methods of the given resource alias, from its value in the given store
     * or from its declaration (see {@link #getMustCallValue}).
     *
     * @param alias a resource alias
     * @param mcStore the must-call checker's store, or null
     * @param mcAtf the must-call checker's annotated type factory
     * @param rlAtf the Resource Leak Annotated Type Factory
     * @return the must-call methods of {@code alias}, or null if its must-call type is not a
     *     {@code @MustCall} type, such as MustCallUnknown
     */
    private static @Nullable List<String> getMustCallMethodsOfAlias(
        ResourceAlias alias,
        @Nullable CFStore mcStore,
        MustCallAnnotatedTypeFactory mcAtf,
        RLCCalledMethodsAnnotatedTypeFactory rlAtf) {
      AnnotationMirror mcAnno = getMustCallValue(alias, mcStore, mcAtf);
      if (!AnnotationUtils.areSameByName(mcAnno, MustCall.class.getCanonicalName())) {
        // MustCallUnknown; cannot be satisfied
        return null;
      }
      List<String> annoVals = rlAtf.getMustCallValues(mcAnno);
      // Really, annoVals should never be empty here; we should not have created the
      // obligation in the first place.
      // TODO: add an assertion that annoVals is non-empty and address any failures
      return annoVals;
    }

    /**
     * Gets the must-call type associated with the given resource alias, falling back on the
     * declared type if there is no refined type for the alias in the store.
     *
     * @param alias a resource alias
     * @param mcStore the must-call checker's store
     * @param mcAtf the must-call checker's annotated type factory
     * @return the annotation from the must-call type hierarchy associated with {@code alias}
     */
    private static AnnotationMirror getMustCallValue(
        ResourceAlias alias, @Nullable CFStore mcStore, MustCallAnnotatedTypeFactory mcAtf) {
      JavaExpression reference = alias.reference;
      CFValue value = mcStore == null ? null : mcStore.getValue(reference);
      if (value != null) {
        AnnotationMirror result =
            AnnotationUtils.getAnnotationByClass(value.getAnnotations(), MustCall.class);
        if (result != null) {
          return result;
        }
        // The value might be a resource with @MustCallUnknown type, such as a Socket returned
        // as `@MustCallUnknown Object`. Return @MustCallUnknown rather than falling back to the
        // declared type.
        if (AnnotationUtils.containsSame(value.getAnnotations(), mcAtf.TOP)) {
          return mcAtf.TOP;
        }
      }

      AnnotationMirror result =
          mcAtf.getAnnotatedType(alias.element).getAnnotationInHierarchy(mcAtf.TOP);
      if (result != null && !AnnotationUtils.areSame(result, mcAtf.TOP)) {
        return result;
      }
      // There wasn't an @MustCall annotation for it in the store and the type factory has no
      // information, so fall back to the default must-call type for the class.
      // TODO: we currently end up in this case when checking a call to the return type
      // of a returns-receiver method on something with a MustCall type; for example,
      // see tests/socket/ZookeeperReport6.java. We should instead use a poly type if we can.
      TypeElement typeElt = TypesUtils.getTypeElement(reference.getType());
      if (typeElt == null) {
        // typeElt is null if reference.getType() was not a class, interface, annotation
        // type, or enum -- that is, was not an annotatable type.
        // That happens rarely, such as when it is a wildcard type. In these cases, fall
        // back on a safe default: top.
        return mcAtf.TOP;
      }
      if (typeElt.asType().getKind() == TypeKind.VOID) {
        // Void types can't have methods called on them, so returning bottom is safe.
        return mcAtf.BOTTOM;
      }

      return mcAtf.getAnnotatedType(typeElt).getPrimaryAnnotationInHierarchy(mcAtf.TOP);
    }

    @Override
    public String toString() {
      return "Obligation: resourceAliases="
          + Iterables.toString(resourceAliases)
          + ", whenToEnforce="
          + whenToEnforce;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
      if (this == obj) {
        return true;
      }
      if (obj == null || getClass() != obj.getClass()) {
        return false;
      }
      Obligation that = (Obligation) obj;
      return this.resourceAliases.equals(that.resourceAliases)
          && this.whenToEnforce.equals(that.whenToEnforce);
    }

    @Override
    public int hashCode() {
      return Objects.hash(resourceAliases, whenToEnforce);
    }
  }

  // Is there a different Obligation on every line of the program, or is Obligation mutable?
  // (Or maybe Obligation is abstractly mutable when you consider the @MustCall types that are not
  // recorded in Obligation's representation.)  Could you clarify?  I found the first paragraph
  // confusing, including "correspond to".
  /**
   * A resource alias is a reference through which a must-call obligation can be satisfied. Any
   * must-call obligation might be satisfiable through one or more resource aliases. An {@link
   * Obligation} tracks one set of resource aliases that correspond to one must-call obligation in
   * the program.
   *
   * <p>A resource alias is always owning; non-owning aliases are, by definition, not tracked.
   *
   * <p>Internally, a resource alias is represented by a pair of a {@link JavaExpression} (the
   * "reference" through which the must-call obligations for the alias set to which it belongs can
   * be satisfied) and a tree that "assigns" the reference.
   */
  /*package-private*/ static class ResourceAlias {

    /** An expression from the source code or a temporary variable for an expression. */
    public final JavaExpression reference;

    /** The element for {@link #reference}. */
    public final Element element;

    /** The tree at which {@code reference} was assigned, for the purpose of error reporting. */
    public final Tree tree;

    /**
     * True if this ResourceAlias was derived from a parameter to a method that was annotated as
     * {@link MustCallAlias}. If so, the obligation containing this resource alias must be
     * discharged only in one of the following ways:
     *
     * <ul>
     *   <li>it is passed to another method or constructor in an @MustCallAlias position, and then
     *       the enclosing method returns that method's result, or the call is a super() constructor
     *       call annotated with {@link MustCallAlias}, or
     *   <li>it is stored in an owning field of the class under analysis
     * </ul>
     */
    public final boolean derivedFromMustCallAliasParam;

    /**
     * Create a new resource alias. This constructor should only be used if the resource alias was
     * not derived from a method parameter annotated as {@link MustCallAlias}.
     *
     * @param reference the local variable
     * @param tree the tree
     */
    public ResourceAlias(LocalVariable reference, Tree tree) {
      this(reference, reference.getElement(), tree);
    }

    /**
     * Create a new resource alias. This constructor should only be used if the resource alias was
     * not derived from a method parameter annotated as {@link MustCallAlias}.
     *
     * @param reference the reference
     * @param element the element for the given reference
     * @param tree the tree
     */
    public ResourceAlias(JavaExpression reference, Element element, Tree tree) {
      this(reference, element, tree, false);
    }

    /**
     * Create a new resource alias.
     *
     * @param reference the reference
     * @param element the element for the reference
     * @param tree the tree
     * @param derivedFromMustCallAliasParam true iff this resource alias was created because of an
     *     {@link MustCallAlias} parameter
     */
    public ResourceAlias(
        JavaExpression reference,
        Element element,
        Tree tree,
        boolean derivedFromMustCallAliasParam) {
      this.reference = reference;
      this.element = element;
      this.tree = tree;
      this.derivedFromMustCallAliasParam = derivedFromMustCallAliasParam;
    }

    @Override
    public String toString() {
      return "(ResourceAlias: reference: " + reference + " |||| tree: " + tree + ")";
    }

    @Override
    public boolean equals(@Nullable Object o) {
      if (this == o) {
        return true;
      }
      if (o == null || getClass() != o.getClass()) {
        return false;
      }
      ResourceAlias that = (ResourceAlias) o;
      return reference.equals(that.reference) && tree.equals(that.tree);
    }

    @Override
    public int hashCode() {
      return Objects.hash(reference, tree);
    }

    /**
     * Returns an appropriate String for representing this in an error message. In particular, if
     * {@link #reference} is a temporary variable, we return the String representation of {@link
     * #tree}, to avoid exposing the temporary name (which has no meaning for the user) in the error
     * message.
     *
     * @return an appropriate String for representing this in an error message
     */
    public String stringForErrorMessage() {
      String referenceStr = reference.toString();
      // We assume that any temporary variable name will not be a syntactically-valid
      // identifier or keyword.
      return !SourceVersion.isIdentifier(referenceStr)
          ? TreeUtils.toStringTruncated(tree, 50)
          : referenceStr;
    }
  }

  /**
   * Creates a consistency analyzer. Typically, the type factory's postAnalyze method would
   * instantiate a new consistency analyzer using this constructor and then call {@link
   * #analyze(ControlFlowGraph)}.
   *
   * @param rlc the resource leak checker
   */
  public MustCallConsistencyAnalyzer(ResourceLeakChecker rlc) {
    this.cmAtf =
        (RLCCalledMethodsAnnotatedTypeFactory)
            ResourceLeakUtils.getRLCCalledMethodsChecker(rlc).getTypeFactory();
    this.checker = rlc;
    this.permitStaticOwning = checker.hasOption("permitStaticOwning");
    this.permitInitializationLeak = checker.hasOption("permitInitializationLeak");
    this.noLightweightOwnership = checker.hasOption(MustCallChecker.NO_LIGHTWEIGHT_OWNERSHIP);
    this.countMustCall = checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL);
  }

  /**
   * The main function of the consistency dataflow analysis. The analysis tracks dataflow facts
   * ("Obligations") of type {@link Obligation}, each representing a set of owning resource aliases
   * for some value with a non-empty {@code @MustCall} obligation. The set of tracked Obligations is
   * guaranteed to include at least one Obligation for each actual resource in the program, but
   * might include other, spurious Obligations, too (that is, it is a conservative
   * over-approximation of the true Obligation set).
   *
   * <p>The analysis improves its precision by removing Obligations from tracking when it can prove
   * that they do not represent real resources. For example, it is not necessary to track
   * expressions with empty {@code @MustCall} obligations, because they are trivially fulfilled. Nor
   * is tracking non-owning aliases necessary, because by definition they cannot be used to fulfill
   * must-call obligations.
   *
   * @param cfg the control flow graph of the method to check
   */
  // TODO: This analysis is currently implemented directly using a worklist; in the future, it
  // should be rewritten to use the dataflow framework of the Checker Framework.
  public void analyze(ControlFlowGraph cfg) {
    // The `visited` map maps every analysis state that has been added to the worklist, including
    // states that have not yet been analyzed, to its version with the latest count keys.
    Map<BlockWithObligations, BlockWithObligations> visited = new HashMap<>();
    Deque<BlockWithObligations> worklist = new ArrayDeque<>();

    // Add any owning parameters to the initial set of variables to track.
    BlockWithObligations entry =
        new BlockWithObligations(cfg.getEntryBlock(), computeOwningParameters(cfg));
    worklist.add(entry);
    visited.put(entry, entry);

    while (!worklist.isEmpty()) {
      BlockWithObligations current = worklist.remove();
      @SuppressWarnings(
          "interning:not.interned") // a newer object for the same state has more count keys
      boolean superseded = visited.get(current) != current;
      if (superseded) {
        continue;
      }
      propagateObligationsToSuccessorBlocks(
          cfg, current.obligations, current.block, visited, worklist);
    }
  }

  /**
   * Update a set of Obligations to account for a method or constructor invocation.
   *
   * @param obligations the Obligations to update
   * @param node the method or constructor invocation
   * @param exceptionType a description of the outgoing CFG edge from the node: {@code null} to
   *     indicate normal return, or a {@link TypeMirror} to indicate a subclass of the given
   *     throwable class was thrown
   */
  private void updateObligationsForInvocation(
      Set<Obligation> obligations, Node node, @Nullable TypeMirror exceptionType) {
    removeObligationsAtOwnershipTransferToParameters(obligations, node, exceptionType);
    if (node instanceof MethodInvocationNode min
        && cmAtf.canCreateObligations()
        && cmAtf.hasCreatesMustCallFor(min)) {
      checkCreatesMustCallForInvocation(obligations, min, exceptionType);
    }

    if (!shouldTrackInvocationResult(obligations, node, false)) {
      return;
    }

    updateObligationsWithInvocationResult(obligations, node, exceptionType, true);
  }

  /**
   * Checks that an invocation of a CreatesMustCallFor method is valid.
   *
   * <p>Such an invocation is valid if any of the conditions in {@link
   * #isValidCreatesMustCallForExpression(Set, JavaExpression, Tree, TreePath, TypeMirror)} is true
   * for each expression in the argument to the CreatesMustCallFor annotation. As a special case,
   * the invocation of a CreatesMustCallFor method with "this" as its expression is permitted if the
   * "this" denotes the object that the code around the invocation is constructing (invoking a
   * constructor already creates an obligation); see {@link #isUnderConstruction}. If none of these
   * conditions is true for any of the expressions, this method issues a reset.not.owning error.
   *
   * <p>For soundness, this method also guarantees that if any of the expressions in the
   * CreatesMustCallFor annotation has a tracked Obligation, any tracked resource aliases of it will
   * be removed (lest the analysis conclude that it is already closed because one of these aliases
   * was closed before the method was invoked). Aliases created after the CreatesMustCallFor method
   * is invoked are still permitted.
   *
   * @param obligations the currently-tracked Obligations; this value is side-effected if there is
   *     an Obligation in it which tracks any expression from the CreatesMustCallFor annotation as
   *     one of its resource aliases
   * @param node a method invocation node, invoking a method with a CreatesMustCallFor annotation
   * @param exceptionType a description of the outgoing CFG edge from the node: {@code null} to
   *     indicate normal return, or a {@link TypeMirror} to indicate a subclass of the given
   *     throwable class was thrown
   */
  private void checkCreatesMustCallForInvocation(
      Set<Obligation> obligations, MethodInvocationNode node, @Nullable TypeMirror exceptionType) {

    @SuppressWarnings("nullness:assignment") // an invocation node has a tree
    @NonNull MethodInvocationTree invocation = node.getTree();
    // For an artificial invocation, such as the invocation of iterator() that an enhanced for loop
    // desugars to, this is the path to the source code construct that the invocation implements.
    TreePath currentPath = node.getTreePath();
    List<JavaExpression> unmatchableTargets = new ArrayList<>(0);
    List<JavaExpression> cmcfExpressions =
        createsMustCallForTargetsAtInvocation(node, unmatchableTargets);
    List<JavaExpression> missing = new ArrayList<>(unmatchableTargets);
    for (JavaExpression cmcfExpression : cmcfExpressions) {
      JavaExpression expression = superToThisOfEnclosingClass(cmcfExpression, currentPath);
      if (!isValidCreatesMustCallForExpression(
          obligations, expression, invocation, currentPath, exceptionType)) {
        missing.add(expression);
      }
    }

    if (missing.isEmpty()) {
      // All expressions matched one of the rules, so the invocation is valid.
      return;
    }

    // Special case for invocations of CreatesMustCallFor("this") methods on the object under
    // construction, in a constructor, a field initializer, or an initializer block.  There can be
    // more than one such object, as for "this" and "Outer.this" in an initializer of an anonymous
    // class that a constructor of Outer instantiates.  An unmatchable target need not be an object
    // under construction, even if its class is.
    boolean allMissingAreUnderConstruction = unmatchableTargets.isEmpty();
    for (JavaExpression m : missing) {
      if (!(m instanceof ThisReference thisReference
          && isUnderConstruction(
              TypesUtils.getTypeElement(thisReference.getType()), currentPath))) {
        allMissingAreUnderConstruction = false;
        break;
      }
    }
    if (allMissingAreUnderConstruction) {
      return;
    }

    StringJoiner missingStrs = new StringJoiner(",");
    for (JavaExpression m : missing) {
      String s = m.toString();
      missingStrs.add(s.equals("this") ? s + " of type " + m.getType() : s);
    }
    // An artificial invocation, such as the invocation of iterator() that an enhanced for loop
    // desugars to, has no position in the source code.  Report the error at the source code
    // construct that the invocation implements, such as the enhanced for loop.
    Tree errorTree = node.getInSource() ? node.getTree() : node.getTreePath().getLeaf();
    checker.reportError(
        errorTree,
        "reset.not.owning",
        node.getTarget().getMethod().getSimpleName().toString(),
        missingStrs.toString());
  }

  /**
   * Returns the targets of the {@code @CreatesMustCallFor} annotations of the method that {@code
   * node} invokes, viewpoint-adapted to the invocation.
   *
   * <p>Viewpoint adaptation replaces every {@code this} reference in a target with the receiver of
   * the invocation, even a qualified {@code Outer.this} that denotes an enclosing object of the
   * receiver rather than the receiver itself. When the receiver is a (possibly implicit or
   * qualified) {@code this} whose class declares the invoked method, the receiver is the object
   * that the code around the invocation runs on or one of its enclosing objects, so a qualified
   * {@code Outer.this} target denotes the same object at the invocation as at the declaration of
   * the invoked method. This method retains such a target unadapted, so that it is not mistaken for
   * the receiver. For example, an initializer of an anonymous class does not construct the {@code
   * Outer.this} that a method of the anonymous class resets, unless the anonymous class is
   * instantiated during the construction of that object.
   *
   * <p>For an inherited method, such as one that the receiver {@code super} invokes, a qualified
   * {@code Outer.this} target need not denote the same object at the invocation as at the
   * declaration, because a qualified superclass constructor invocation such as {@code
   * other.super()} can give the superclass a different enclosing object than the subclass. This
   * method omits such a target from the result and adds it, unadapted, to {@code
   * unmatchableTargets}: no rule can validate the reset of it.
   *
   * @param node a method invocation
   * @param unmatchableTargets a list to which this method adds the qualified {@code Outer.this}
   *     targets of an inherited method that a {@code this} or (possibly qualified) {@code super}
   *     receiver invokes
   * @return the targets of the {@code @CreatesMustCallFor} annotations of the method that {@code
   *     node} invokes, viewpoint-adapted to the invocation, other than the ones that this method
   *     adds to {@code unmatchableTargets}
   */
  private List<JavaExpression> createsMustCallForTargetsAtInvocation(
      MethodInvocationNode node, List<JavaExpression> unmatchableTargets) {
    List<JavaExpression> adaptedTargets =
        CreatesMustCallForToJavaExpression.getCreatesMustCallForExpressionsAtInvocation(
            node, cmAtf, cmAtf);
    JavaExpression receiver = JavaExpression.fromNode(node.getTarget().getReceiver());
    // A (possibly qualified) `super`, as in `super.m()`, `Outer.super.m()`, or `Iface.super.m()`.
    boolean isSuperReceiver =
        receiver instanceof SuperReference || qualifierOfQualifiedSuper(receiver) != null;
    if (!(receiver instanceof ThisReference || isSuperReceiver)) {
      return adaptedTargets;
    }
    ExecutableElement method = node.getTarget().getMethod();
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
    // If the method is inherited, then the enclosing objects of the receiver can differ from those
    // of the part of the receiver that the declaring class constructs, as for a subclass whose
    // constructor invokes `other.super()`.  A `super` receiver always invokes an inherited method.
    boolean isInherited =
        isSuperReceiver
            || !Objects.equals(TypesUtils.getTypeElement(receiver.getType()), declaringClass);
    MustCallAnnotatedTypeFactory mcAtf = cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);
    List<JavaExpression> result = new ArrayList<>(adaptedTargets.size());
    for (String targetString :
        RLCCalledMethodsVisitor.getCreatesMustCallForValues(method, mcAtf, cmAtf)) {
      JavaExpression target;
      try {
        target = StringToJavaExpression.atMethodDecl(targetString, method, checker);
      } catch (JavaExpressionParseException e) {
        // Do not issue an error here, because it would be a duplicate.  The call to
        // getCreatesMustCallForExpressionsAtInvocation above issues it.
        continue;
      }
      if (target instanceof Unknown || target instanceof SuperReference) {
        // The call to getCreatesMustCallForExpressionsAtInvocation above issues an error.
        continue;
      }
      boolean isQualifiedOuterThis =
          target instanceof ThisReference
              && !Objects.equals(TypesUtils.getTypeElement(target.getType()), declaringClass);
      if (isQualifiedOuterThis && isInherited) {
        // The target is an enclosing object of the part of the receiver that the declaring class
        // constructs.  The code around the invocation cannot name that object, so no rule can
        // validate the reset of it.
        unmatchableTargets.add(target);
        continue;
      }
      if (target instanceof ThisReference) {
        if (!isQualifiedOuterThis) {
          // The target is the receiver.  Do not use `atMethodInvocation`, which adapts `this` to a
          // `super` receiver as a `this` whose type is the superclass.  `areSame` would not match
          // that to the caller's `this`; see `superToThisOfEnclosingClass`.
          target = receiver;
        }
      } else {
        target = target.atMethodInvocation(node);
        if (target instanceof Unknown) {
          // The call to getCreatesMustCallForExpressionsAtInvocation above issues an error.
          continue;
        }
      }
      // ThisReference#equals ignores the type, so compare with areSame.
      boolean isDuplicate = false;
      for (JavaExpression previous : result) {
        if (areSame(target, previous)) {
          isDuplicate = true;
          break;
        }
      }
      if (!isDuplicate) {
        result.add(target);
      }
    }
    return result;
  }

  /** The kinds of trees that {@link #classUnderConstruction} searches for. */
  private static final Set<Tree.Kind> METHOD_LAMBDA_OR_CLASS_KINDS;

  static {
    METHOD_LAMBDA_OR_CLASS_KINDS = EnumSet.copyOf(TreeUtils.classTreeKinds());
    METHOD_LAMBDA_OR_CLASS_KINDS.add(Tree.Kind.METHOD);
    METHOD_LAMBDA_OR_CLASS_KINDS.add(Tree.Kind.LAMBDA_EXPRESSION);
  }

  /**
   * Returns the path to the class whose constructor, field initializer, or initializer block
   * contains the leaf of {@code path}, or null if no such code contains the leaf, or if a lambda or
   * a method within such code contains the leaf. Such code runs only while a constructor of the
   * class constructs the object that an unqualified {@code this} in the code denotes. A lambda body
   * can run after construction, as can the body of a method of an anonymous class.
   *
   * @param path a path
   * @return the path to the class whose constructor, field initializer, or initializer block
   *     contains the leaf of {@code path}, not within a lambda or a method; or null if there is no
   *     such class
   */
  private static @Nullable TreePath classUnderConstruction(TreePath path) {
    TreePath enclosingPath = TreePathUtil.pathTillOfKind(path, METHOD_LAMBDA_OR_CLASS_KINDS);
    if (enclosingPath == null) {
      return null;
    }
    Tree enclosing = enclosingPath.getLeaf();
    if (enclosing instanceof MethodTree method) {
      return TreeUtils.isConstructor(method)
          ? TreePathUtil.pathTillClass(enclosingPath.getParentPath())
          : null;
    }
    // If `enclosing` is a class, then the leaf is in a field initializer or an initializer block.
    return enclosing instanceof ClassTree ? enclosingPath : null;
  }

  /**
   * Returns true if a {@code this} reference whose class is {@code thisClass} at the leaf of {@code
   * path} denotes an object under construction; that is, if {@code thisClass} is the class that
   * {@link #classUnderConstruction} returns or, when that class is anonymous, a class under
   * construction at the instantiation of the anonymous class. A program instantiates an anonymous
   * class where it declares the class, so the initializers of the anonymous class run while the
   * code around the instantiation runs. A {@code this} reference whose class is some other
   * enclosing class, such as the implicit receiver of a field of an enclosing class, denotes an
   * object that is not under construction.
   *
   * @param thisClass the class of a {@code this} reference
   * @param path a path
   * @return true if a {@code this} reference whose class is {@code thisClass} at the leaf of {@code
   *     path} denotes an object under construction
   */
  private static boolean isUnderConstruction(@Nullable TypeElement thisClass, TreePath path) {
    if (thisClass == null) {
      return false;
    }
    TreePath classPath = classUnderConstruction(path);
    while (classPath != null) {
      if (Objects.equals(
          thisClass, TreeUtils.elementFromDeclaration((ClassTree) classPath.getLeaf()))) {
        return true;
      }
      TreePath parentPath = classPath.getParentPath();
      if (parentPath == null || !(parentPath.getLeaf() instanceof NewClassTree)) {
        // The class is not anonymous.
        return false;
      }
      classPath = classUnderConstruction(parentPath);
    }
    return false;
  }

  /**
   * Returns {@code expression}, or the {@code this} reference that denotes the same object if
   * {@code expression} is a (possibly qualified) {@code super}. Thus, a method annotated as
   * {@code @CreatesMustCallFor("this")} can call a {@code @CreatesMustCallFor("this")} method
   * through {@code super}, as in {@code super.reset()}.
   *
   * <ul>
   *   <li>An unqualified {@code super}, or an interface-qualified {@code Iface.super}, denotes the
   *       innermost enclosing object, {@code this}. In {@code Iface.super}, the interface name
   *       selects a default method of a direct superinterface of the innermost enclosing class; it
   *       does not name an enclosing object.
   *   <li>A class-qualified {@code Outer.super} denotes the object that {@code Outer.this} denotes,
   *       which is an enclosing object if {@code Outer} is not the innermost enclosing class.
   * </ul>
   *
   * <p>{@link JavaExpression#superToThis} does not suffice, because the {@code this} reference that
   * it returns has the type of the superclass. {@link #areSame} compares {@code this} references by
   * type, so it would not match that reference to {@code this} in the {@code @CreatesMustCallFor}
   * annotation of the method that encloses the invocation.
   *
   * @param expression an element of an invoked method's {@code @CreatesMustCallFor} annotation,
   *     viewpoint-adapted to the invocation
   * @param invocationPath the path to the invocation
   * @return {@code expression}, or, if {@code expression} is a (possibly qualified) {@code super},
   *     a {@code this} reference whose type is the class whose object {@code expression} denotes,
   *     as it is in the {@code @CreatesMustCallFor} annotation of a method of that class
   */
  public static JavaExpression superToThisOfEnclosingClass(
      JavaExpression expression, TreePath invocationPath) {
    TypeElement qualifier = qualifierOfQualifiedSuper(expression);
    if (qualifier != null && !qualifier.getKind().isInterface()) {
      // A class-qualified `Outer.super` denotes `Outer.this`.
      return new ThisReference(qualifier.asType());
    }
    if (!(expression instanceof SuperReference) && qualifier == null) {
      return expression;
    }
    // An unqualified `super`, or an interface-qualified `Iface.super`, denotes `this`.
    ClassTree enclosingClass = TreePathUtil.enclosingClass(invocationPath);
    if (enclosingClass == null) {
      return expression;
    }
    return new ThisReference(TreeUtils.typeOf(enclosingClass));
  }

  /**
   * If {@code expression} is a qualified {@code super}, as in {@code Outer.super} or {@code
   * Iface.super}, returns the class or interface that qualifies it. Otherwise, returns null. The
   * CFG represents a qualified {@code super} as a field access whose field is named "super" and
   * whose receiver is a class name, so {@link JavaExpression#fromNode} converts it to a {@link
   * FieldAccess} rather than to a {@link SuperReference}.
   *
   * @param expression an expression
   * @return the class or interface that qualifies {@code expression} if it is a qualified {@code
   *     super}; otherwise null
   */
  public static @Nullable TypeElement qualifierOfQualifiedSuper(JavaExpression expression) {
    if (expression instanceof FieldAccess fieldAccess
        && fieldAccess.getReceiver() instanceof ClassName className
        && fieldAccess.getField().getSimpleName().contentEquals("super")) {
      return TypesUtils.getTypeElement(className.getType());
    }
    return null;
  }

  /**
   * Checks the validity of the given expression from an invoked method's {@link
   * org.checkerframework.checker.mustcall.qual.CreatesMustCallFor} annotation. Helper method for
   * {@link #checkCreatesMustCallForInvocation(Set, MethodInvocationNode, TypeMirror)}.
   *
   * <p>An expression is valid if one of the following conditions is true:
   *
   * <ul>
   *   <li>1) the expression is an owning pointer,
   *   <li>2) the expression already has a tracked Obligation (i.e., there is already a resource
   *       alias in some Obligation's resource alias set that refers to the expression), or
   *   <li>3) the method in which the invocation occurs also has an @CreatesMustCallFor annotation,
   *       with the same expression.
   * </ul>
   *
   * @param obligations the currently-tracked Obligations; this value is side-effected if there is
   *     an Obligation in it which tracks {@code expression} as one of its resource aliases
   * @param expression an element of a method's @CreatesMustCallFor annotation
   * @param invocation the invocation of the method from whose @CreatesMustCallFor annotation {@code
   *     expression} came
   * @param invocationPath the path to {@code invocation}; for an artificial invocation, such as the
   *     invocation of iterator() that an enhanced for loop desugars to, the path to the source code
   *     construct that the invocation implements
   * @param exceptionType a description of the outgoing CFG edge from the invocation: {@code null}
   *     to indicate normal return, or a {@link TypeMirror} to indicate a subclass of the given
   *     throwable class was thrown
   * @return true iff the expression is valid, as defined above
   */
  private boolean isValidCreatesMustCallForExpression(
      Set<Obligation> obligations,
      JavaExpression expression,
      Tree invocation,
      TreePath invocationPath,
      @Nullable TypeMirror exceptionType) {
    if (expression instanceof FieldAccess fa) {
      Element elt = fa.getField();
      if (!noLightweightOwnership && cmAtf.hasOwning(elt)) {
        // The expression is an Owning field.  This satisfies case 1.
        return true;
      }
    } else if (expression instanceof LocalVariable lv) {
      Element elt = lv.getElement();
      if (!noLightweightOwnership && cmAtf.hasOwning(elt)) {
        // The expression is an Owning formal parameter. Note that this cannot actually
        // be a local variable (despite expressions's type being LocalVariable) because
        // the @Owning annotation can only be written on methods, parameters, and fields;
        // formal parameters are also represented by LocalVariable in the bodies of methods.
        // This satisfies case 1.
        return true;
      } else {
        Obligation toRemove = null;
        Obligation toAdd = null;
        for (Obligation obligation : obligations) {
          ResourceAlias alias = obligation.getResourceAlias(expression);
          if (alias != null) {
            // This satisfies case 2 above. Remove all its aliases, then return below.
            if (toRemove != null) {
              throw new TypeSystemError(
                  "tried to remove multiple sets containing a reset expression at once");
            }
            toRemove = obligation;
            // -AcountMustCall treats the invocation as creating a new resource, which toAdd
            // tracks.  Treating the invocation as creating a resource could over-count, because
            // @CreatesMustCallFor doesn't guarantee that a new resource is created: it just
            // means that a new resource might have been created.  The @CreatesMustCallFor
            // method is responsible for the resource that the replaced Obligation tracked.  If
            // the invocation throws an exception, then the replaced resource is still
            // outstanding, so toAdd retains the replaced Obligation's keys.  If the expression
            // is a target of the enclosing method's @CreatesMustCallFor annotation, then the
            // enclosing method's caller counts the new resource, so toAdd also retains the
            // replaced Obligation's keys.
            ImmutableSet<Object> countKeys =
                exceptionType == null
                        && checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL)
                        && !isEnclosingCreatesMustCallForTarget(expression, invocationPath)
                    ? countFoundObligation(
                        new CreatesMustCallForKey(invocation, expression), expression.getType())
                    : obligation.countKeys;
            toAdd = new Obligation(ImmutableSet.of(alias), obligation.whenToEnforce, countKeys);
          }
        }

        if (toRemove != null) {
          assert toAdd != null : "@AssumeAssertion(nullness): toAdd is set whenever toRemove is";
          obligations.remove(toRemove);
          addObligation(obligations, toAdd);
          // This satisfies case 2.
          return true;
        }
      }
    }

    // This satisfies case 3 if the result is true.
    return isEnclosingCreatesMustCallForTarget(expression, invocationPath);
  }

  /**
   * Returns true if the given expression is a target of the {@code @CreatesMustCallFor} annotation
   * of the method that encloses the given invocation. Returns false if a lambda or a named class
   * within that method encloses the invocation: the lambda body, or an initializer of the named
   * class, can run after the method returns, outside the method's {@code @CreatesMustCallFor}
   * contract (see {@link #runsOnlyDuringEnclosingMethod}).
   *
   * @param expression an element of an invoked method's @CreatesMustCallFor annotation
   * @param invocationPath the path to the invocation of the method from whose @CreatesMustCallFor
   *     annotation {@code expression} came
   * @return true iff {@code expression} is a target of the enclosing method's
   *     {@code @CreatesMustCallFor} annotation, and no lambda or named class within that method
   *     encloses the invocation
   */
  private boolean isEnclosingCreatesMustCallForTarget(
      JavaExpression expression, TreePath invocationPath) {
    // TODO: Getting this every time is inefficient if a method has many @CreatesMustCallFor
    // annotations, but that should be rare.
    if (!runsOnlyDuringEnclosingMethod(invocationPath)) {
      return false;
    }
    MethodTree callerMethodTree = TreePathUtil.enclosingMethod(invocationPath);
    if (callerMethodTree == null) {
      return false;
    }
    ExecutableElement callerMethodElt = TreeUtils.elementFromDeclaration(callerMethodTree);
    MustCallAnnotatedTypeFactory mcAtf = cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);
    List<String> callerCmcfValues =
        RLCCalledMethodsVisitor.getCreatesMustCallForValues(callerMethodElt, mcAtf, cmAtf);
    if (callerCmcfValues.isEmpty()) {
      return false;
    }
    for (String callerCmcfValue : callerCmcfValues) {
      JavaExpression callerTarget;
      try {
        callerTarget =
            StringToJavaExpression.atMethodBody(callerCmcfValue, callerMethodTree, checker);
      } catch (JavaExpressionParseException e) {
        // Do not issue an error here, because it would be a duplicate.
        // The error will be issued by the Transfer class of the checker,
        // via the CreatesMustCallForElementSupplier interface.
        callerTarget = null;
      }

      if (areSame(expression, callerTarget)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the two JavaExpressions are the same. This is identical to calling equals() on
   * one of them, with two exceptions: the second expression can be null, and {@code this}
   * references are compared using their underlying type. (ThisReference#equals always returns true,
   * which is probably a bug and isn't accurate in the case of nested classes.)
   *
   * @param target a JavaExpression
   * @param enclosingTarget another, possibly null, JavaExpression
   * @return true iff they represent the same program element
   */
  private boolean areSame(JavaExpression target, @Nullable JavaExpression enclosingTarget) {
    if (enclosingTarget == null) {
      return false;
    }
    if (enclosingTarget instanceof ThisReference && target instanceof ThisReference) {
      return enclosingTarget.getType().toString().equals(target.getType().toString());
    } else {
      return enclosingTarget.equals(target);
    }
  }

  /**
   * Given a node representing a method or constructor call, updates the set of Obligations to
   * account for the result, which is treated as a new resource alias. Adds the new resource alias
   * to the set of an Obligation in {@code obligations}: either an existing Obligation if the result
   * is definitely resource-aliased with it, or a new Obligation if not.
   *
   * @param obligations the currently-tracked Obligations. This is always side-effected: either a
   *     new resource alias is added to the resource alias set of an existing Obligation, or a new
   *     Obligation with a single-element resource alias set is created and added.
   * @param node the invocation node whose result is to be tracked; must be {@link
   *     MethodInvocationNode} or {@link ObjectCreationNode}
   * @param exceptionType a description of the outgoing CFG edge from the node: {@code null} to
   *     indicate normal return, or a {@link TypeMirror} to indicate a subclass of the given
   *     throwable class was thrown
   * @param count true if -AcountMustCall should count the result as a found obligation
   */
  /*package-private*/ void updateObligationsWithInvocationResult(
      Set<Obligation> obligations, Node node, @Nullable TypeMirror exceptionType, boolean count) {
    @SuppressWarnings("nullness:assignment") // an invocation node has a tree
    @NonNull Tree tree = node.getTree();
    // Only track the result of the call if there is a temporary variable for the call node
    // (because if there is no temporary, then the invocation must produce an untrackable value,
    // such as a primitive type).
    LocalVariableNode tmpVar = cmAtf.getTempVarForNode(node);
    if (tmpVar == null) {
      return;
    }

    // `mustCallAliases` is a (possibly-empty) list of arguments passed in a MustCallAlias
    // position.
    List<Node> mustCallAliases = getMustCallAliasArgumentNodes(node);
    // If call returns @This, add the receiver to mustCallAliases.
    boolean returnsThis =
        node instanceof MethodInvocationNode && cmAtf.returnsThis((MethodInvocationTree) tree);
    if (returnsThis) {
      mustCallAliases.add(
          removeCastsAndGetTmpVarIfPresent(
              ((MethodInvocationNode) node).getTarget().getReceiver()));
    }

    if (mustCallAliases.isEmpty()) {
      // If mustCallAliases is an empty List, add tmpVarAsResourceAlias to a new set.
      ResourceAlias tmpVarAsResourceAlias = new ResourceAlias(new LocalVariable(tmpVar), tree);
      ImmutableSet<Object> countKeys =
          count && cmAtf.declaredTypeHasMustCall(tree)
              ? countFoundObligation(tmpVar.getElement(), node.getType())
              : NOT_COUNTED;
      addObligation(
          obligations,
          new Obligation(ImmutableSet.of(tmpVarAsResourceAlias), MethodExitKind.ALL, countKeys));
    } else {
      for (Node mustCallAlias : mustCallAliases) {
        if (mustCallAlias instanceof FieldAccessNode) {
          // Do not track the call result if the MustCallAlias argument is a field.
          // Handling of @Owning fields is a completely separate check, and there is never
          // a need to track an alias of a non-@Owning field, as by definition such a
          // field does not have must-call obligations!
        } else if (mustCallAlias instanceof LocalVariableNode mca) {
          // If mustCallAlias is a local variable already being tracked, add
          // tmpVarAsResourceAlias to the set containing mustCallAlias.
          Obligation obligationContainingMustCallAlias = getObligationForVar(obligations, mca);
          if (obligationContainingMustCallAlias != null) {
            ResourceAlias tmpVarAsResourceAlias =
                new ResourceAlias(
                    new LocalVariable(tmpVar),
                    tmpVar.getElement(),
                    tree,
                    obligationContainingMustCallAlias.derivedFromMustCallAlias());
            Set<ResourceAlias> newResourceAliasSet =
                FluentIterable.from(obligationContainingMustCallAlias.resourceAliases)
                    .append(tmpVarAsResourceAlias)
                    .toSet();
            // A wrapper, such as a JDK stream that wraps a stream of a user-defined class, is
            // counted if the Obligation of the object that it wraps is not counted on some path.
            // A method that returns its receiver creates no object, so it is never counted.
            // If the invocation throws an exception, then no wrapper is returned, so the wrapped
            // Obligation keeps its count keys.
            ImmutableSet<Object> countKeys = obligationContainingMustCallAlias.countKeys;
            if (count
                && exceptionType == null
                && countKeys.contains(CountMarker.UNCOUNTED)
                && !returnsThis
                && cmAtf.declaredTypeHasMustCall(tree)) {
              ImmutableSet<Object> wrapperKeys =
                  countFoundObligation(tmpVar.getElement(), node.getType());
              if (!wrapperKeys.contains(CountMarker.UNCOUNTED)) {
                // On the paths where the wrapped Obligation is not counted, the wrapper is.
                ImmutableSet.Builder<Object> newKeys = ImmutableSet.builder();
                for (Object key : countKeys) {
                  if (!key.equals(CountMarker.UNCOUNTED)) {
                    newKeys.add(key);
                  }
                }
                countKeys = newKeys.addAll(wrapperKeys).build();
              }
            }
            obligations.remove(obligationContainingMustCallAlias);
            addObligation(
                obligations,
                new Obligation(
                    newResourceAliasSet,
                    obligationContainingMustCallAlias.whenToEnforce,
                    countKeys));
            // It is not an error if there is no Obligation containing the must-call
            // alias. In that case, what has usually happened is that no Obligation was
            // created in the first place.
            // For example, when checking the invocation of a "wrapper stream"
            // constructor, if the argument in the must-call alias position is some
            // stream with no must-call obligations like a ByteArrayInputStream, then no
            // Obligation object will have been created for it and therefore
            // obligationContainingMustCallAlias will be null.
          }
        }
      }
    }
  }

  /**
   * Returns true if the result of the given method or constructor invocation node should be tracked
   * in {@code obligations}. In some cases, there is no need to track the result because the
   * must-call obligations are already satisfied in some other way or there cannot possibly be
   * must-call obligations because of the structure of the code.
   *
   * <p>Specifically, an invocation result does NOT need to be tracked if any of the following is
   * true:
   *
   * <ul>
   *   <li>The invocation is a call to a {@code this()} or {@code super()} constructor.
   *   <li>The method's return type is annotated with MustCallAlias and the argument passed in this
   *       invocation in the corresponding position is an owning field.
   *   <li>The method's return type is non-owning, which can either be because the method has no
   *       return type or because the return type is annotated with {@link NotOwning}.
   * </ul>
   *
   * <p>This method can also side-effect {@code obligations}, if node is a super or this constructor
   * call with MustCallAlias annotations, by removing that Obligation.
   *
   * @param obligations the current set of Obligations, which might be side-effected
   * @param node the invocation node to check; must be {@link MethodInvocationNode} or {@link
   *     ObjectCreationNode}
   * @param isMustCallInference true if this method is invoked as part of a MustCall inference
   * @return true iff the result of {@code node} should be tracked in {@code obligations}
   */
  public boolean shouldTrackInvocationResult(
      Set<Obligation> obligations, Node node, boolean isMustCallInference) {
    Tree callTree = node.getTree();
    if (callTree instanceof NewClassTree newClassTree) {
      // Constructor results from new expressions are tracked as long as the declared type has
      // a non-empty @MustCall annotation.
      ExecutableElement executableElement = TreeUtils.elementFromUse(newClassTree);
      TypeElement typeElt = TypesUtils.getTypeElement(ElementUtils.getType(executableElement));
      return typeElt == null
          || !cmAtf.hasEmptyMustCallValue(typeElt)
          || !cmAtf.hasEmptyMustCallValue(newClassTree);
    }

    // Now callTree.getKind() == Tree.Kind.METHOD_INVOCATION.
    MethodInvocationTree methodInvokeTree = (MethodInvocationTree) callTree;

    // For must call inference, we do not want to bail out on tracking the obligations for
    // 'this()' or 'super()' calls because this tracking is necessary to correctly infer the
    // @MustCallAlias annotation for the constructor and its aliasing parameter.
    if (!isMustCallInference
        && (TreeUtils.isSuperConstructorCall(methodInvokeTree)
            || TreeUtils.isThisConstructorCall(methodInvokeTree))) {
      List<Node> mustCallAliasArguments = getMustCallAliasArgumentNodes(node);
      // If there is a MustCallAlias argument that is also in the set of Obligations, then
      // remove it; its must-call obligation has been fulfilled by being passed on to the
      // MustCallAlias constructor (because a this/super constructor call can only occur in
      // the body of another constructor).
      for (Node mustCallAliasArgument : mustCallAliasArguments) {
        if (mustCallAliasArgument instanceof LocalVariableNode lvn) {
          removeObligationsContainingVar(obligations, lvn);
        }
      }
      return false;
    }
    return !returnTypeIsMustCallAliasWithUntrackable((MethodInvocationNode) node)
        && shouldTrackReturnType((MethodInvocationNode) node);
  }

  /**
   * Returns true if this node represents a method invocation of a must-call-alias method, where the
   * argument in the must-call-alias position is untrackable: an owning field or a pointer that is
   * guaranteed to be non-owning, such as {@code "this"} or a non-owning field. Owning fields are
   * handled by the rest of the checker, not by this algorithm, so they are "untrackable".
   * Non-owning fields and this nodes are guaranteed to be non-owning, and are therefore also
   * "untrackable". Because both owning and non-owning fields are untrackable (and there are no
   * other kinds of fields), this method returns true for all field accesses.
   *
   * @param node a method invocation node
   * @return true if this is the invocation of a method whose return type is MCA with an owning
   *     field or a definitely non-owning pointer
   */
  private boolean returnTypeIsMustCallAliasWithUntrackable(MethodInvocationNode node) {
    List<Node> mustCallAliasArguments = getMustCallAliasArgumentNodes(node);
    for (Node mustCallAliasArg : mustCallAliasArguments) {
      if (!(mustCallAliasArg instanceof FieldAccessNode || mustCallAliasArg instanceof ThisNode)) {
        return false;
      }
    }
    return !mustCallAliasArguments.isEmpty();
  }

  /**
   * Transfer ownership of any locals passed as arguments to {@code @Owning} parameters at a method
   * or constructor call by removing the Obligations corresponding to those locals.
   *
   * @param obligations the current set of Obligations, which is side-effected to remove Obligations
   *     for locals that are passed as owning parameters to the method or constructor
   * @param node a method or constructor invocation node
   * @param exceptionType a description of the outgoing CFG edge from the node: {@code null} to
   *     indicate normal return, or a {@link TypeMirror} to indicate a subclass of the given
   *     throwable class was thrown
   */
  private void removeObligationsAtOwnershipTransferToParameters(
      Set<Obligation> obligations, Node node, @Nullable TypeMirror exceptionType) {

    if (exceptionType != null) {
      // Do not transfer ownership if the called method throws an exception.
      return;
    }

    if (noLightweightOwnership) {
      // Never transfer ownership to parameters, matching the default in the analysis built
      // into Eclipse.
      return;
    }

    List<Node> arguments = getArgumentsOfInvocation(node);
    List<? extends VariableElement> parameters = getParametersOfInvocation(node);

    if (arguments.size() != parameters.size()) {
      // This could happen, e.g., with varargs, or with strange cases like generated Enum
      // constructors. In the varargs case (i.e. if the varargs parameter is owning),
      // only the first of the varargs arguments will actually get transferred: the second
      // and later varargs arguments will continue to be tracked at the call-site.
      // For now, just skip this case - the worst that will happen is a false positive in
      // cases like the varargs one described above.
      // TODO allow for ownership transfer here if needed in future
      return;
    }
    for (int i = 0; i < arguments.size(); i++) {
      Node n = removeCastsAndGetTmpVarIfPresent(arguments.get(i));
      if (n instanceof LocalVariableNode local) {
        if (varTrackedInObligations(obligations, local)) {

          // check if parameter has an @Owning annotation
          VariableElement parameter = parameters.get(i);
          if (cmAtf.hasOwning(parameter)) {
            Obligation localObligation = getObligationForVar(obligations, local);
            // Passing to an owning parameter is not sufficient to resolve the
            // obligation created from a MustCallAlias parameter, because the
            // enclosing method must actually return the value.
            if (!localObligation.derivedFromMustCallAlias()) {
              // Transfer ownership!
              obligations.remove(localObligation);
            }
          }
        }
      }
    }
  }

  /**
   * If the return type of the enclosing method is {@code @Owning}, treat the must-call obligations
   * of the return expression as satisfied by removing all references to them from {@code
   * obligations}.
   *
   * <p>This method does not transfer ownership if an enclosing finally block can discard the
   * returned value (see {@link #finallyCanDiscardReturnedValue}), because then the caller might not
   * receive the value. That test is lexical: a jump anywhere in the finally block prevents the
   * transfer, even if the jump is conditional and the finally block completes normally on some
   * path. On such a path, the caller does receive the value, so the Resource Leak Checker issues a
   * false positive.
   *
   * @param obligations the current set of tracked Obligations. If ownership is transferred, it is
   *     side-effected to remove any Obligations that are resource-aliased to the return node.
   * @param cfg the CFG of the enclosing method
   * @param node a return node, which must have an expression
   */
  private void updateObligationsForOwningReturn(
      Set<Obligation> obligations, ControlFlowGraph cfg, ReturnNode node) {
    if (isTransferOwnershipAtReturn(cfg) && !finallyCanDiscardReturnedValue(node.getTree())) {
      @SuppressWarnings("nullness:assignment") // the return node has an expression
      @NonNull Node returnExpr = node.getResult();
      returnExpr = getTempVarOrNode(returnExpr);
      if (returnExpr instanceof LocalVariableNode lvn) {
        removeObligationsContainingVar(
            obligations,
            lvn,
            MustCallAliasHandling.NO_SPECIAL_HANDLING,
            MethodExitKind.ONLY_NORMAL_RETURN);
      }
    }
  }

  /**
   * Returns true if a finally block can discard the value that {@code returnTree} returns. That
   * happens when {@code returnTree} is in the try block or a catch block of a try statement whose
   * finally block can complete abruptly by a jump, such as {@code return other;}: see {@link
   * #canJumpOutOf}. Then the method returns a different value, or no value, instead of the value of
   * {@code returnTree}.
   *
   * <p>A finally block that throws an exception also discards the value, but then the method exits
   * exceptionally, and the analysis enforces the value's obligation on exceptional exit.
   *
   * @param returnTree a return statement
   * @return true if a finally block can discard the value that {@code returnTree} returns
   */
  private boolean finallyCanDiscardReturnedValue(ReturnTree returnTree) {
    TreePath path = cmAtf.getPath(returnTree);
    if (path == null) {
      return false;
    }
    Tree child = returnTree;
    for (TreePath parentPath = path.getParentPath();
        parentPath != null;
        parentPath = parentPath.getParentPath()) {
      Tree parent = parentPath.getLeaf();
      if (parent instanceof MethodTree
          || parent instanceof LambdaExpressionTree
          || parent instanceof ClassTree) {
        return false;
      }
      if (parent instanceof TryTree tryTree) {
        BlockTree finallyBlock = tryTree.getFinallyBlock();
        @SuppressWarnings("interning:not.interned") // reference equality of AST nodes
        boolean inFinallyBlock = child == finallyBlock;
        if (finallyBlock != null && !inFinallyBlock && canJumpOutOf(finallyBlock)) {
          return true;
        }
      }
      child = parent;
    }
    return false;
  }

  /**
   * Returns true if {@code block} contains a return statement, or a break, continue, or yield
   * statement whose target is outside {@code block}. Such a statement makes {@code block} complete
   * abruptly. This method ignores the bodies of lambda expressions and classes in {@code block}.
   *
   * @param block a block
   * @return true if a jump can make {@code block} complete abruptly
   */
  private static boolean canJumpOutOf(BlockTree block) {
    return Boolean.TRUE.equals(new JumpOutScanner().scan(block, null));
  }

  /**
   * A scanner that returns true if the scanned tree contains a return statement, or a break,
   * continue, or yield statement whose target is outside the scanned tree. The scanner ignores the
   * bodies of lambda expressions and classes. Each instance scans only one tree.
   */
  private static class JumpOutScanner extends TreeScanner<Boolean, Void> {

    /**
     * The trees that this scanner has entered. The target of a break, continue, or yield statement
     * encloses the statement, so this scanner has entered the target if it is within the scanned
     * tree.
     */
    private final Set<Tree> entered = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Creates a JumpOutScanner. */
    JumpOutScanner() {}

    @Override
    public Boolean scan(Tree tree, Void p) {
      if (tree != null) {
        entered.add(tree);
      }
      return super.scan(tree, p);
    }

    @Override
    public Boolean reduce(Boolean r1, Boolean r2) {
      return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
    }

    @Override
    public Boolean visitReturn(ReturnTree tree, Void p) {
      return true;
    }

    @Override
    public Boolean visitBreak(BreakTree tree, Void p) {
      return !entered.contains(((JCTree.JCBreak) tree).target);
    }

    @Override
    public Boolean visitContinue(ContinueTree tree, Void p) {
      return !entered.contains(((JCTree.JCContinue) tree).target);
    }

    @Override
    public Boolean visitYield(YieldTree tree, Void p) {
      return !entered.contains(((JCTree.JCYield) tree).target);
    }

    @Override
    public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      return false;
    }

    @Override
    public Boolean visitClass(ClassTree tree, Void p) {
      return false;
    }
  }

  /**
   * Helper method that gets the temporary node corresponding to {@code node}, if one exists. If
   * not, this method returns its input.
   *
   * @param node a node
   * @return the temporary for node, or node if no temporary exists
   */
  /*package-private*/ Node getTempVarOrNode(Node node) {
    Node temp = cmAtf.getTempVarForNode(node);
    if (temp != null) {
      return temp;
    }
    return node;
  }

  /**
   * Should ownership be transferred to the return type of the method corresponding to a CFG?
   * Returns true when there is no {@link NotOwning} annotation on the return type.
   *
   * @param cfg the CFG of the method
   * @return true iff ownership should be transferred to the return type of the method corresponding
   *     to a CFG
   */
  private boolean isTransferOwnershipAtReturn(ControlFlowGraph cfg) {
    if (noLightweightOwnership) {
      // If not using LO, default to always transfer at return, just like Eclipse does.
      return true;
    }

    UnderlyingAST underlyingAST = cfg.getUnderlyingAST();
    if (underlyingAST instanceof UnderlyingAST.CFGMethod cfgMethod) {
      // TODO: lambdas? In that case false is returned below, which means that ownership will
      //  not be transferred.
      MethodTree method = cfgMethod.getMethod();
      ExecutableElement executableElement = TreeUtils.elementFromDeclaration(method);
      return !cmAtf.hasNotOwning(executableElement);
    }
    return false;
  }

  /**
   * Updates a set of Obligations to account for an assignment. Assigning to an owning field might
   * remove Obligations, assigning to a resource variable might remove obligations, assigning to a
   * new local variable might modify an Obligation (by increasing the size of its resource alias
   * set), etc.
   *
   * @param obligations the set of Obligations to update
   * @param assignmentNode the assignment
   */
  private void updateObligationsForAssignment(
      Set<Obligation> obligations, AssignmentNode assignmentNode) {
    Node lhs = assignmentNode.getTarget();
    Tree lhsTree = lhs.getTree();
    if (lhsTree == null) {
      return;
    }
    Element lhsElement = TreeUtils.elementFromTree(lhsTree);
    if (lhsElement == null) {
      return;
    }
    // Use the temporary variable for the rhs if it exists.
    Node rhsExpr = NodeUtils.removeCasts(assignmentNode.getExpression());
    Node rhs = getTempVarOrNode(rhsExpr);

    // Ownership transfer to @Owning field.
    if (lhsElement.getKind() == ElementKind.FIELD) {
      boolean isOwningField = !noLightweightOwnership && cmAtf.hasOwning(lhsElement);
      // Check that the must-call obligations of the lhs have been satisfied, if the field is
      // non-final and owning.
      if (isOwningField && cmAtf.canCreateObligations() && !ElementUtils.isFinal(lhsElement)) {
        checkReassignmentToOwningField(obligations, assignmentNode);
      }

      // Remove Obligations from local variables, now that the owning field is responsible.
      // (When obligation creation is turned off, non-final fields cannot take ownership.)
      if (isOwningField
          && rhs instanceof LocalVariableNode rhsVar
          && (cmAtf.canCreateObligations() || ElementUtils.isFinal(lhsElement))) {

        // Determine which obligations this field assignment can clear.  An assignment to a field
        // of an object under construction (see isUnderConstruction), as in `this.field`,
        // `super.field`, `C.this.field`, or `C.super.field`, only clears obligations on normal
        // return, since on exception the object becomes inaccessible.  This includes an
        // assignment in an initializer of an anonymous class that a constructor instantiates, to
        // a field of the object that the constructor constructs.  An assignment to a field of an
        // already-constructed object, or to a static field, clears them on all exits.  A static
        // field is not part of the object under construction, even if it is accessed through
        // `this` or `super`.
        //
        // The checker analyzes an initializer of an anonymous class separately from the
        // constructor that instantiates the class, so it does not know the constructor's outcome.
        // It is imprecise if the constructor catches an exception that the initializer throws
        // (a false positive), and it is unsound if the initializer completes normally and the
        // constructor then throws (a missed leak).  Fixing either requires tracking obligations
        // from the initializer into the constructor.
        TreePath assignmentPath = pathToAssignment(assignmentNode);
        // The class whose `this` the receiver denotes, or null if the receiver is not a (possibly
        // qualified) `this` or `super`, or if the field is static.
        TypeElement receiverThisClass =
            lhs instanceof FieldAccessNode lhsFan && !ElementUtils.isStatic(lhsElement)
                ? thisClassOfReceiver(lhsFan.getReceiver(), assignmentPath)
                : null;
        boolean receiverIsUnderConstruction =
            isUnderConstruction(receiverThisClass, assignmentPath);
        Set<MethodExitKind> toClear;
        if (receiverIsUnderConstruction) {
          toClear = Collections.singleton(MethodExitKind.NORMAL_RETURN);
        } else {
          toClear = MethodExitKind.ALL;
        }

        // The class of the object whose field is assigned.  If the receiver is a (possibly
        // qualified) `this` or `super`, then it is the class whose `this` the receiver denotes,
        // which can be a subclass of the class that declares the field, as for `super.field`.
        // The subclass can declare additional owning fields.  A cast of the receiver to a subclass
        // of that class, as in `((Sub) this).field`, shows that the object is an instance of the
        // subclass, which can declare additional owning fields.
        TypeElement enclosingType;
        if (receiverThisClass != null) {
          enclosingType =
              mostSpecificClassOfThis(
                  ((FieldAccessNode) lhs).getReceiver(), receiverThisClass, lhsElement);
        } else {
          Element enclosingElem = lhsElement.getEnclosingElement();
          enclosingType =
              enclosingElem != null ? ElementUtils.enclosingTypeElement(enclosingElem) : null;
        }

        // Assigning to an owning field is sufficient to clear a must-call alias obligation
        // in a constructor, if the class of the object has at most one @Owning field,
        // including inherited ones. If the class had multiple owning fields, then a soundness
        // bug would occur: the must call alias relationship would allow the whole class'
        // obligation to be fulfilled by closing only one of the parameters passed to the
        // constructor (but the other owning fields might not actually have had their
        // obligations fulfilled). See test cases checker/tests/resourceleak/TwoOwningMCATest.java
        // and checker/tests/resourceleak/SuperFieldAssignmentInConstructor.java for examples.
        // Assigning to a static field never clears a must-call alias obligation:  a static field
        // is not part of the object, so closing the object need not close the static field.  See
        // checker/tests/resourceleak-permitstaticowning/StaticOwningFieldMustCallAlias.java.
        // In a constructor, assigning to a field of an object other than the one that the
        // constructor returns, as in `other.field`, never clears a must-call alias obligation:
        // closing the returned object need not close that field.  See
        // checker/tests/resourceleak/MustCallAliasNotThis.java.
        Tree enclosingMethodOrLambda = TreePathUtil.enclosingMethodOrLambda(assignmentPath);
        boolean inConstructor =
            enclosingMethodOrLambda instanceof MethodTree enclosingMethod
                && TreeUtils.isConstructor(enclosingMethod);
        if (enclosingType != null
            && !ElementUtils.isStatic(lhsElement)
            && hasAtMostOneOwningField(enclosingType)
            && (receiverIsUnderConstruction || !inConstructor)) {
          removeObligationsContainingVar(
              obligations, rhsVar, MustCallAliasHandling.NO_SPECIAL_HANDLING, toClear);
        } else {
          removeObligationsContainingVar(
              obligations,
              rhsVar,
              MustCallAliasHandling.RETAIN_OBLIGATIONS_DERIVED_FROM_A_MUST_CALL_ALIAS_PARAMETER,
              toClear);
        }

        // Finally, if any obligations containing this var remain, then closing the field
        // will satisfy them.  Here we are overly cautious and only track final fields.  In
        // the future we could perhaps relax this guard with careful handling for field
        // reassignments.
        if (ElementUtils.isFinal(lhsElement)) {
          addAliasToObligationsContainingVar(
              obligations,
              rhsVar,
              new ResourceAlias(JavaExpression.fromNode(lhs), lhsElement, lhs.getTree()));
        }
      }
    } else if (lhs instanceof LocalVariableNode lhsVar) {
      updateObligationsForPseudoAssignment(obligations, assignmentNode, lhsVar, rhs);
    }
  }

  /**
   * Returns the most specific class that the object a field-access receiver denotes is known to be
   * an instance of. The receiver denotes an object of class {@code thisClass}; each cast in the
   * receiver, as in {@code ((Sub) this)}, and the class that declares the accessed field might show
   * that the object is an instance of a subclass of {@code thisClass}.
   *
   * @param receiver the receiver of a field access, which denotes the {@code this} of {@code
   *     thisClass}, possibly through casts
   * @param thisClass the class whose {@code this} {@code receiver} denotes
   * @param field the accessed field
   * @return the most specific of {@code thisClass}, the classes that the casts in {@code receiver}
   *     convert to, and the class that declares {@code field}, among those that are subtypes of
   *     {@code thisClass}
   */
  private TypeElement mostSpecificClassOfThis(Node receiver, TypeElement thisClass, Element field) {
    Types types = cmAtf.getProcessingEnv().getTypeUtils();
    List<TypeElement> candidates = new ArrayList<>();
    while (receiver instanceof TypeCastNode cast) {
      // The erasure of a type variable or an intersection type is the class that bounds it.
      TypeElement castClass = TypesUtils.getTypeElement(types.erasure(cast.getType()));
      if (castClass != null) {
        candidates.add(castClass);
      }
      receiver = cast.getOperand();
    }
    TypeElement fieldClass = ElementUtils.enclosingTypeElement(field);
    if (fieldClass != null) {
      candidates.add(fieldClass);
    }
    TypeElement result = thisClass;
    for (TypeElement candidate : candidates) {
      if (types.isSubtype(types.erasure(candidate.asType()), types.erasure(result.asType()))) {
        result = candidate;
      }
    }
    return result;
  }

  /**
   * Returns true iff the given type element has 0 or 1 @Owning instance fields, including inherited
   * ones. Static fields do not count, because they are not part of an instance of the class.
   *
   * @param element an element for a class
   * @return true iff element has no more than 1 owning instance field
   */
  private boolean hasAtMostOneOwningField(TypeElement element) {
    List<VariableElement> fields = ElementUtils.getAllFieldsIn(element, cmAtf.getElementUtils());
    // Has an owning field already been encountered?
    boolean hasOwningField = false;
    for (VariableElement field : fields) {
      if (!ElementUtils.isStatic(field) && cmAtf.hasOwning(field)) {
        if (hasOwningField) {
          return false;
        } else {
          hasOwningField = true;
        }
      }
    }
    // We haven't seen two owning fields, so there must be 1 or 0.
    return true;
  }

  /**
   * Add a new alias to all Obligations that have {@code var} in their resource-alias set. This
   * method should be used when {@code var} and {@code newAlias} definitely point to the same object
   * in memory.
   *
   * @param obligations the set of Obligations to modify
   * @param var a variable
   * @param newAlias a new {@link ResourceAlias} to add
   */
  private void addAliasToObligationsContainingVar(
      Set<Obligation> obligations, LocalVariableNode var, ResourceAlias newAlias) {
    Iterator<Obligation> it = obligations.iterator();
    List<Obligation> newObligations = new ArrayList<>();

    while (it.hasNext()) {
      Obligation obligation = it.next();
      if (obligation.canBeSatisfiedThrough(var)) {
        it.remove();

        Set<ResourceAlias> newAliases = new LinkedHashSet<>(obligation.resourceAliases);
        newAliases.add(newAlias);

        newObligations.add(
            new Obligation(newAliases, obligation.whenToEnforce, obligation.countKeys));
      }
    }

    for (Obligation newObligation : newObligations) {
      addObligation(obligations, newObligation);
    }
  }

  /**
   * Remove any Obligations that contain {@code var} in their resource-alias set.
   *
   * @param obligations the set of Obligations to modify
   * @param var a variable
   */
  /*package-private*/ void removeObligationsContainingVar(
      Set<Obligation> obligations, LocalVariableNode var) {
    removeObligationsContainingVar(
        obligations, var, MustCallAliasHandling.NO_SPECIAL_HANDLING, MethodExitKind.ALL);
  }

  /**
   * Helper type for {@link #removeObligationsContainingVar(Set, LocalVariableNode,
   * MustCallAliasHandling, Set)}.
   */
  private enum MustCallAliasHandling {
    /**
     * Obligations derived from {@link MustCallAlias} parameters do not require special handling,
     * and they should be removed like any other obligation.
     */
    NO_SPECIAL_HANDLING,

    /**
     * Obligations derived from {@link MustCallAlias} parameters are not satisfied and should be
     * retained.
     */
    RETAIN_OBLIGATIONS_DERIVED_FROM_A_MUST_CALL_ALIAS_PARAMETER,
  }

  /**
   * Remove Obligations that contain {@code var} in their resource-alias set.
   *
   * <p>Some operations do not satisfy all Obligations. For instance, assigning to a field in a
   * constructor only satisfies Obligations when the constructor exits normally (i.e., without
   * throwing an exception). The last two arguments to this method can be used to retain some
   * Obligations in special circumstances.
   *
   * @param obligations the set of Obligations to modify
   * @param var a variable
   * @param mustCallAliasHandling how to treat Obligations derived from {@link MustCallAlias}
   *     parameters
   * @param whatToClear the kind of Obligations to remove
   */
  private void removeObligationsContainingVar(
      Set<Obligation> obligations,
      LocalVariableNode var,
      MustCallAliasHandling mustCallAliasHandling,
      Set<MethodExitKind> whatToClear) {
    List<Obligation> newObligations = new ArrayList<>();

    Iterator<Obligation> it = obligations.iterator();
    while (it.hasNext()) {
      Obligation obligation = it.next();

      if (obligation.canBeSatisfiedThrough(var)
          && (mustCallAliasHandling == MustCallAliasHandling.NO_SPECIAL_HANDLING
              || !obligation.derivedFromMustCallAlias())) {
        it.remove();

        Set<MethodExitKind> whenToEnforce = new HashSet<>(obligation.whenToEnforce);
        whenToEnforce.removeAll(whatToClear);

        if (!whenToEnforce.isEmpty()) {
          newObligations.add(
              new Obligation(obligation.resourceAliases, whenToEnforce, obligation.countKeys));
        }
      }
    }

    for (Obligation newObligation : newObligations) {
      addObligation(obligations, newObligation);
    }
  }

  /**
   * Update a set of tracked Obligations to account for a (pseudo-)assignment to some variable, as
   * in a gen-kill dataflow analysis problem. That is, add ("gen") and remove ("kill") resource
   * aliases from Obligations in the {@code obligations} set as appropriate based on the
   * (pseudo-)assignment performed by {@code node}. This method might also remove an Obligation
   * entirely if the analysis concludes that its resource alias set is empty because the last
   * tracked alias to it has been overwritten (including checking that the must-call obligations
   * were satisfied before the assignment).
   *
   * <p>Pseudo-assignments can include operations that "assign" to a temporary variable, exposing
   * the possible value flow into the variable. E.g., for a ternary expression {@code b ? x : y}
   * whose temporary variable is {@code t}, this method might process "assignments" {@code t = x}
   * and {@code t = y}, thereby capturing the two possible values of {@code t}.
   *
   * @param obligations the tracked Obligations, which will be side-effected
   * @param node the node performing the pseudo-assignment; it is not necessarily an assignment node
   * @param lhsVar the left-hand side variable for the pseudo-assignment
   * @param rhs the right-hand side for the pseudo-assignment, which must have been converted to a
   *     temporary variable (via a call to {@link
   *     RLCCalledMethodsAnnotatedTypeFactory#getTempVarForNode})
   */
  /*package-private*/ void updateObligationsForPseudoAssignment(
      Set<Obligation> obligations, Node node, LocalVariableNode lhsVar, Node rhs) {
    // Replacements to eventually perform in Obligations.  This map is kept to avoid a
    // ConcurrentModificationException in the loop below.
    Map<Obligation, Obligation> replacements = new LinkedHashMap<>();
    // Cache to reuse on subsequent iterations.
    ResourceAlias aliasForAssignment = null;
    for (Obligation obligation : obligations) {
      // This is a non-null value iff the resource alias set for obligation needs to
      // change because of the pseudo-assignment. The value of this variable is the new
      // alias set for `obligation` if it is non-null.
      Set<ResourceAlias> newResourceAliasesForObligation = null;

      // Always kill the lhs var if it is present in the resource alias set for this
      // Obligation by removing it from the resource alias set.
      ResourceAlias aliasForLhs = obligation.getResourceAlias(lhsVar);
      if (aliasForLhs != null) {
        newResourceAliasesForObligation = new LinkedHashSet<>(obligation.resourceAliases);
        newResourceAliasesForObligation.remove(aliasForLhs);
      }
      // If rhs is a variable tracked in the Obligation's resource alias set, gen the lhs
      // by adding it to the resource alias set.
      if (rhs instanceof LocalVariableNode rhsVar && obligation.canBeSatisfiedThrough(rhsVar)) {
        if (newResourceAliasesForObligation == null) {
          newResourceAliasesForObligation = new LinkedHashSet<>(obligation.resourceAliases);
        }
        if (aliasForAssignment == null) {
          // It is possible to observe assignments to temporary variables, e.g.,
          // synthetic assignments to ternary expression variables in the CFG.  For such
          // cases, use the tree associated with the temp var for the resource alias,
          // as that is the tree where errors should be reported.
          Tree treeForAlias =
              cmAtf.isTempVar(lhsVar) ? cmAtf.getTreeForTempVar(lhsVar) : node.getTree();
          aliasForAssignment = new ResourceAlias(new LocalVariable(lhsVar), treeForAlias);
        }
        newResourceAliasesForObligation.add(aliasForAssignment);
        // Remove temp vars from tracking once they are assigned to another location.
        if (cmAtf.isTempVar(rhsVar)) {
          ResourceAlias aliasForRhs = obligation.getResourceAlias(rhsVar);
          if (aliasForRhs != null) {
            newResourceAliasesForObligation.remove(aliasForRhs);
          }
        }
      }

      // If no changes were made to the resource alias set, there is no need to update the
      // Obligation.
      if (newResourceAliasesForObligation == null) {
        continue;
      }

      if (newResourceAliasesForObligation.isEmpty()) {
        // Because the last reference to the resource has been overwritten, check the
        // must-call obligation.
        MustCallAnnotatedTypeFactory mcAtf =
            cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);
        checkMustCall(
            obligation,
            cmAtf.getStoreBefore(node),
            mcAtf.getStoreBefore(node),
            "variable overwritten by assignment " + node.getTree());
        replacements.put(obligation, null);
      } else {
        replacements.put(
            obligation,
            new Obligation(
                newResourceAliasesForObligation, obligation.whenToEnforce, obligation.countKeys));
      }
    }

    // Finally, update the set of Obligations according to the replacements.  Remove every
    // replaced Obligation before adding any replacement, so that a replacement is not combined
    // with an Obligation that is itself replaced.
    obligations.removeAll(replacements.keySet());
    for (Obligation replacement : replacements.values()) {
      if (replacement != null && !replacement.resourceAliases.isEmpty()) {
        addObligation(obligations, replacement);
      }
    }
  }

  /**
   * Issues an error if assignment {@code node} is not valid.
   *
   * <p>This method issues "required.method.not.called" at {@code node} if the called methods type
   * of the lhs before the assignment does not satisfy the must-call obligations of the field, and
   * it issues the errors of {@link #checkEnclosingMethodIsCreatesMustCallFor} at the method that
   * encloses {@code node}. It issues no error if {@code checker.shouldSkipUses} is true for the
   * field, as when the {@code -AskipUses} command-line option matches the class that declares the
   * field.
   *
   * <p>Despite the name of this method, the argument {@code node} might be the first and only
   * assignment to a field.
   *
   * @param obligations current tracked Obligations
   * @param node an assignment to a non-final, owning field
   */
  private void checkReassignmentToOwningField(Set<Obligation> obligations, AssignmentNode node) {

    Node lhsNode = node.getTarget();

    if (!(lhsNode instanceof FieldAccessNode lhs)) {
      throw new TypeSystemError(
          "checkReassignmentToOwningField: non-field node "
              + node
              + " of class "
              + node.getClass());
    }

    Node receiver = lhs.getReceiver();

    if (permitStaticOwning && receiver instanceof ClassNameNode) {
      return;
    }

    // TODO: it would be better to defer getting the path until after checking
    // for a CreatesMustCallFor annotation, because getting the path can be expensive.
    // It might be possible to exploit the CFG structure to find the enclosing
    // method (rather than using the path, as below), because if a method is being
    // analyzed then it should be the root of the CFG (I think).
    TreePath currentPath = pathToAssignment(node);
    MethodTree enclosingMethodTree = TreePathUtil.enclosingMethod(currentPath);

    if (enclosingMethodTree == null) {
      // The assignment is taking place outside of a method:  in a variable declaration's
      // initializer or in an initializer block.
      // The Resource Leak Checker issues no error if the assignment is a field initializer.
      if (node.getTree() instanceof VariableTree) {
        // An assignment to a field that is also a declaration must be a field initializer
        // (VARIABLE Trees are only used for declarations).  Assignment in a field
        // initializer is always permitted.
        return;
      } else if (permitInitializationLeak
          && TreePathUtil.isTopLevelAssignmentInInitializerBlock(currentPath)) {
        // This is likely not reassignment; if reassignment, the number of assignments that
        // were not warned about is limited to other initializations (is not unbounded).
        // This behavior is unsound; see InstanceInitializer.java test case.
        return;
      } else {
        // Issue an error if the field has a non-empty must-call type.
        MustCallAnnotatedTypeFactory mcTypeFactory =
            cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);
        AnnotationMirror mcAnno =
            mcTypeFactory.getAnnotatedType(lhs.getElement()).getPrimaryAnnotation(MustCall.class);
        List<String> mcValues =
            AnnotationUtils.getElementValueArray(
                mcAnno, mcTypeFactory.getMustCallValueElement(), String.class);
        if (mcValues.isEmpty()) {
          return;
        }
        VariableElement lhsElement = TreeUtils.variableElementFromTree(lhs.getTree());
        checker.countFailedObligation(lhsElement);
        if (!checker.shouldSkipUses(lhsElement)) {
          checker.reportError(
              node.getTree(),
              "required.method.not.called",
              formatMissingMustCallMethods(mcValues),
              "field " + lhsElement.getSimpleName().toString(),
              lhsElement.asType().toString(),
              "Field assignment outside method or declaration might overwrite field's current"
                  + " value");
        }
        return;
      }
    } else if (permitInitializationLeak && TreeUtils.isConstructor(enclosingMethodTree)) {
      @SuppressWarnings("nullness:dereference.of.nullable") // a constructor has an enclosing class
      Element enclosingClassElement =
          TreeUtils.elementFromDeclaration(enclosingMethodTree).getEnclosingElement();
      if (ElementUtils.isTypeElement(enclosingClassElement)) {
        Element receiverTypeElement = TypesUtils.getTypeElement(receiver.getType());
        if (Objects.equals(enclosingClassElement, receiverTypeElement)) {
          return;
        }
      }
    } else if (TreeUtils.isConstructor(enclosingMethodTree)) {
      // If this assignment is the first write to the private field in this constructor,
      // then do not throw non-final owning field reassignment error.
      // (If the field is not private, conservatively throw the owning file reassignment error.)
      ExecutableElement elementFromDeclaration =
          TreeUtils.elementFromDeclaration(enclosingMethodTree);
      @SuppressWarnings("nullness:dereference.of.nullable") // a constructor has an enclosing class
      Element enclosingClassElement = elementFromDeclaration.getEnclosingElement();
      Element receiverTypeElement = TypesUtils.getTypeElement(receiver.getType());
      if (Objects.equals(enclosingClassElement, receiverTypeElement)) {
        VariableElement lhsElement = lhs.getElement();
        if (lhsElement.getModifiers().contains(Modifier.PRIVATE)
            && ConstructorFirstWriteAnalysis.isFirstWriteToFieldInConstructor(
                node.getTree(), lhsElement, enclosingMethodTree, cmAtf)) {
          // Safe; first assignment in constructor.
          return;
        }
      }
    }

    // Check that there is a corresponding CreatesMustCallFor annotation, unless this is
    // 1) an assignment to a field of a newly-declared local variable whose scope does not
    // extend beyond the method's body (and which therefore could not be targeted by an
    // annotation on the method declaration), or 2) the rhs is a null literal (so there's
    // nothing to reset).  A cast does not change which object the receiver denotes.
    if (!(NodeUtils.removeCasts(receiver) instanceof LocalVariableNode receiverLvn
            && varTrackedInObligations(obligations, receiverLvn))
        && !(node.getExpression() instanceof NullLiteralNode)) {
      checkEnclosingMethodIsCreatesMustCallFor(node, enclosingMethodTree, currentPath);
    }

    // The following code handles a special case where the field being assigned is itself
    // getting passed in an owning position to another method on the RHS of the assignment.
    // For example, if the field's type is a class whose constructor takes another instance
    // of itself (such as a node in a linked list) in an owning position, re-assigning the
    // field to a new instance that takes the field's value as an owning parameter is safe
    // (the new value has taken responsibility for closing the old value). In such a case,
    // it is not required that the must-call obligation of the field be satisfied via method
    // calls before the assignment, since the invoked method will take ownership of the
    // object previously referenced by the field and handle the obligation. This fixes the
    // false positive in https://github.com/typetools/checker-framework/issues/5971.
    Node rhs = node.getExpression();
    if (!noLightweightOwnership
        && (rhs instanceof ObjectCreationNode || rhs instanceof MethodInvocationNode)) {

      List<Node> arguments = getArgumentsOfInvocation(rhs);
      List<? extends VariableElement> parameters = getParametersOfInvocation(rhs);

      if (arguments.size() == parameters.size()) {
        for (int i = 0; i < arguments.size(); i++) {
          VariableElement param = parameters.get(i);
          if (cmAtf.hasOwning(param)) {
            Node argument = arguments.get(i);
            if (argument.equals(lhs)) {
              return;
            }
          }
        }
      } else {
        // This could happen, e.g., with varargs, or with strange cases like generated Enum
        // constructors. In the varargs case (i.e. if the varargs parameter is owning),
        // only the first of the varargs arguments will actually get transferred: the second
        // and later varargs arguments will continue to be tracked at the call-site.
        // For now, just skip this case - the worst that will happen is a false positive in
        // cases like the varargs one described above.
        // TODO allow for ownership transfer here if needed in future, but for now do
        // nothing
      }
    }

    MustCallAnnotatedTypeFactory mcTypeFactory =
        cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);

    // The field being assigned. A store never contains a value for a field access whose receiver
    // contains a cast. A cast does not change which object the receiver denotes, so the stores'
    // facts about `this.f` also hold for `((C) this).f`; look up the field access without any
    // casts.
    JavaExpression lhsExpr = storeExpression(lhs);

    // Get the Must Call type for the field. If there's info about this field in the store, use
    // that. Otherwise, use the declared type of the field
    CFStore mcStore = mcTypeFactory.getStoreBefore(lhs);
    CFValue mcValue = mcStore == null ? null : fieldValue(mcStore, lhsExpr, lhs, currentPath);
    AnnotationMirror mcAnno = null;
    if (mcValue != null) {
      mcAnno = AnnotationUtils.getAnnotationByClass(mcValue.getAnnotations(), MustCall.class);
    }
    if (mcAnno == null) {
      // No stored value (or the stored value is Poly/top), so use the declared type.
      mcAnno =
          mcTypeFactory.getAnnotatedType(lhs.getElement()).getPrimaryAnnotation(MustCall.class);
    }
    // if mcAnno is still null, then the declared type must be something other than
    // @MustCall (probably @MustCallUnknown). Do nothing in this case: a warning
    // about the field will be issued elsewhere (it will be impossible to satisfy its
    // obligations!).
    if (mcAnno == null) {
      return;
    }
    List<String> mcValues =
        AnnotationUtils.getElementValueArray(
            mcAnno, mcTypeFactory.getMustCallValueElement(), String.class);

    if (mcValues.isEmpty()) {
      return;
    }

    // Get the store before the RHS rather than the assignment node, because the CFG always has
    // the RHS first. If the RHS has side-effects, then the assignment node's store will have
    // had its inferred types erased.  The store before the RHS reflects the evaluation of the
    // operands of the RHS, including any resets and any subsequent calls in them.  But if the RHS
    // is itself an invocation of a @CreatesMustCallFor method that resets the field, as in
    // `this.f = this.f.resetAndReturn()`, or that resets the object that contains the field, as in
    // `this.f = this.refillAndReturn()`, then the methods called on the field before the
    // invocation do not satisfy the obligation that the reset creates.  If the reset is of an
    // object that contains the field, then a postcondition of the invocation, such as
    // `@EnsuresCalledMethods(value = "this.f", methods = "close")`, is about the value that the
    // assignment overwrites.  The store after the RHS reflects the postcondition.
    AccumulationStore cmStore;
    boolean isAfterReset = false;
    // A cast of the invocation does not affect what the invocation resets.
    if (NodeUtils.removeCasts(rhs) instanceof MethodInvocationNode rhsInvocation) {
      FieldReset reset = resetOfField(rhsInvocation, lhs, currentPath);
      isAfterReset = reset == FieldReset.CONTAINING_OBJECT;
      cmStore =
          switch (reset) {
            case NONE -> cmAtf.getStoreBefore(rhs);
            case CONTAINING_OBJECT -> storeAfterReset(rhsInvocation, lhsExpr);
            case FIELD -> null;
          };
    } else {
      cmStore = cmAtf.getStoreBefore(rhs);
    }
    AccumulationValue cmValue =
        cmStore == null ? null : fieldValue(cmStore, lhsExpr, lhs, currentPath);
    if (cmValue == null && cmStore != null && isAfterReset) {
      // The postcondition might use a different expression for the field than the assignment does.
      cmValue = valueOfEquivalentField(cmStore, lhs, currentPath);
    }
    AnnotationMirror cmAnno = null;
    if (cmValue != null) { // When store contains the lhs
      cmAnno = calledMethodsAnnotationOf(cmValue);
    }
    if (cmAnno == null) {
      cmAnno = cmAtf.top;
    }
    if (!calledMethodsSatisfyMustCall(mcValues, cmAnno)) {
      VariableElement lhsElement = TreeUtils.variableElementFromTree(lhs.getTree());
      checker.countFailedObligation(lhsElement);
      if (!checker.shouldSkipUses(lhsElement)) {
        checker.reportError(
            node.getTree(),
            "required.method.not.called",
            formatMissingMustCallMethods(mcValues),
            "field " + lhsElement.getSimpleName().toString(),
            lhsElement.asType().toString(),
            " Non-final owning field might be overwritten");
      }
    }
  }

  /**
   * Returns the value of a field in a store, or null if the store has no value for it. A store does
   * not distinguish {@code this.f} from {@code Outer.this.f}, because {@link ThisReference#equals}
   * ignores the type. This method returns null if the store's value was recorded for the same field
   * of a different enclosing object.
   *
   * <p>A store has a single entry for {@code this.f} and {@code Outer.this.f}. The Called Methods
   * transfer function makes the entry describe the field on which a method was most recently
   * called, so after {@code Outer.this.f.m1(); this.f.m2();}, the result for {@code Outer.this.f}
   * is null. However, the entry keeps its first key when facts from a postcondition or from another
   * control flow path are merged into it, so the result can include facts about a different object,
   * which is unsound. Fixing this requires stores to distinguish the two fields.
   *
   * @param <V> the type of the values in the store
   * @param <S> the type of the store
   * @param store a store
   * @param fieldExpr the expression to look up, which is {@code storeExpression(field)}
   * @param field a field access
   * @param path a path to code in the class body that contains {@code field}
   * @return the value of {@code field} in {@code store}, or null if there is none
   */
  private static <V extends CFAbstractValue<V>, S extends CFAbstractStore<V, S>>
      @Nullable V fieldValue(
          S store, JavaExpression fieldExpr, FieldAccessNode field, TreePath path) {
    V value = store.getValue(fieldExpr);
    if (value == null || field.isStatic()) {
      return value;
    }
    ThisReference fieldThis =
        fromNodeWithoutCasts(field, path).containedOfClass(ThisReference.class);
    if (fieldThis == null) {
      return value;
    }
    TypeElement fieldThisClass = TypesUtils.getTypeElement(fieldThis.getType());
    for (FieldAccess key : store.getFieldValues().keySet()) {
      if (key.equals(fieldExpr)) {
        ThisReference keyThis = key.containedOfClass(ThisReference.class);
        TypeElement keyThisClass;
        if (keyThis != null) {
          keyThisClass = TypesUtils.getTypeElement(keyThis.getType());
        } else if (key.containsOfClass(SuperReference.class)) {
          // An unqualified `super` denotes the innermost enclosing object.
          keyThisClass = innermostEnclosingClass(path);
        } else {
          keyThisClass = null;
        }
        // The type of a `this` in a store might be a supertype of the class whose `this` it is, so
        // a difference in type matters only if the type is that of an enclosing object.
        boolean isDifferentObject =
            keyThisClass != null
                && !Objects.equals(keyThisClass, fieldThisClass)
                && isEnclosingClass(keyThisClass, path);
        return isDifferentObject ? null : value;
      }
    }
    return value;
  }

  /**
   * Returns the store's value for an expression that denotes the same field as {@code field}, but
   * that might differ in whether it uses {@code this} or a (possibly qualified) {@code super}. A
   * store has separate entries for {@code this.f} and {@code Outer.super.f}, even if they are the
   * same field. This method distinguishes the fields of different enclosing objects.
   *
   * @param store a store that contains no outdated fact about {@code field}, under any expression
   * @param field a field access
   * @param path a path to code in the class body that contains {@code field}
   * @return the value of an expression in {@code store} that is equivalent to {@code field}, or
   *     null if there is none
   */
  private @Nullable AccumulationValue valueOfEquivalentField(
      AccumulationStore store, FieldAccessNode field, TreePath path) {
    JavaExpression fieldExpr = fromNodeWithoutCasts(field, path);
    for (Map.Entry<FieldAccess, AccumulationValue> entry : store.getFieldValues().entrySet()) {
      if (areSameField(
          superToThisInReceivers(entry.getKey(), path),
          fieldExpr,
          /* isOuterThis= */ false,
          /* permitSubclass= */ false)) {
        return entry.getValue();
      }
    }
    return null;
  }

  /**
   * Returns {@code expr}, but if it is a (possibly qualified) {@code super}, or is a field that is
   * accessed through one, then the {@code super} is replaced by the {@code this} reference that
   * denotes the same object.
   *
   * @param expr an expression
   * @param path a path to code in the class body that contains {@code expr}
   * @return {@code expr}, with {@code super} replaced by {@code this}
   */
  private static JavaExpression superToThisInReceivers(JavaExpression expr, TreePath path) {
    JavaExpression converted = superToThisOfEnclosingClass(expr, path);
    if (converted instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      return new FieldAccess(
          superToThisInReceivers(fieldAccess.getReceiver(), path),
          fieldAccess.getType(),
          fieldAccess.getField());
    }
    return converted;
  }

  /**
   * Returns true if the declaration of {@code clazz} encloses the leaf of {@code path}.
   *
   * @param clazz a class
   * @param path a path
   * @return true if the declaration of {@code clazz} encloses the leaf of {@code path}
   */
  private static boolean isEnclosingClass(TypeElement clazz, TreePath path) {
    for (TreePath p = path; p != null; p = p.getParentPath()) {
      if (p.getLeaf() instanceof ClassTree classTree
          && Objects.equals(clazz, TreeUtils.elementFromDeclaration(classTree))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns false if the {@code this} in {@code fieldExpr} is definitely not an enclosing object of
   * {@code receiver}. That is the case if {@code receiver} is also a {@code this}, and the class of
   * the {@code this} in {@code fieldExpr} is the same as, or is nested within, the class of {@code
   * receiver}: no object encloses itself. For example, within class {@code Inner} that is nested in
   * {@code Outer}, {@code Inner.this} does not enclose {@code Inner.this} or {@code Outer.this},
   * even if {@code Inner} is a subclass of {@code Outer}.
   *
   * @param fieldExpr a field access, converted by {@link #fromNodeWithoutCasts}
   * @param receiver the receiver of an invocation, converted by {@link #fromNodeWithoutCasts}
   * @param path a path to code that contains both expressions
   * @return false if the {@code this} in {@code fieldExpr} is definitely not an enclosing object of
   *     {@code receiver}
   */
  private static boolean mightBeEnclosingObject(
      JavaExpression fieldExpr, JavaExpression receiver, TreePath path) {
    ThisReference fieldThis = fieldExpr.containedOfClass(ThisReference.class);
    if (fieldThis == null || !(receiver instanceof ThisReference)) {
      return true;
    }
    TypeElement fieldThisClass = TypesUtils.getTypeElement(fieldThis.getType());
    TypeElement receiverClass = TypesUtils.getTypeElement(receiver.getType());
    // Search outward for the class of the field's `this`.
    boolean foundReceiverClass = false;
    for (TreePath p = path; p != null; p = p.getParentPath()) {
      if (p.getLeaf() instanceof ClassTree classTree) {
        TypeElement clazz = TreeUtils.elementFromDeclaration(classTree);
        if (clazz == null) {
          continue;
        }
        if (Objects.equals(clazz, fieldThisClass)) {
          // If the receiver's class has not been found, then it is this class or an outer class.
          return foundReceiverClass;
        }
        if (Objects.equals(clazz, receiverClass)) {
          foundReceiverClass = true;
        }
      }
    }
    return true;
  }

  /**
   * Returns a Called Methods store that shows what {@code invocation} guarantees about a field.
   *
   * <p>If the invoked method might assign a field, then the result is the store after {@code
   * invocation}. That store retains no fact about the field from before the invocation, so every
   * fact about the field comes from the method's postconditions or from a predicate that is the
   * field's declared type, which any new value satisfies.
   *
   * <p>By contrast, the store after a side-effect-free method retains the earlier facts, so it does
   * not show what the postconditions guarantee. In that case, the result is a store whose facts
   * about {@code field} come only from the postconditions or, likewise, from a predicate that is
   * the field's declared type.
   *
   * @param invocation a method invocation that resets an object that contains the field
   * @param field the expression that a store uses for the field
   * @return a store that shows what {@code invocation} guarantees about {@code field}, or null if
   *     there is none
   */
  private @Nullable AccumulationStore storeAfterReset(
      MethodInvocationNode invocation, JavaExpression field) {
    ExecutableElement method = invocation.getTarget().getMethod();
    // Like the store after a side-effect-free method, the store after a @SideEffectsOnly method
    // retains the earlier facts about the field, if the annotation does not list the field.
    boolean mightRetainEarlierFacts =
        cmAtf.isSideEffectFree(method) || cmAtf.getSideEffectsOnlyExpressionMap(method) != null;
    return mightRetainEarlierFacts
        ? cmAtf.getStoreWithOnlyPostconditionsAbout(invocation, field)
        : cmAtf.getStoreAfter(invocation);
  }

  /** What a method invocation resets, with respect to a given field access. */
  private enum FieldReset {
    /** The invocation resets neither the field nor an object through which it is accessed. */
    NONE,
    /** The invocation resets an object through which the field is accessed, but not the field. */
    CONTAINING_OBJECT,
    /** The invocation resets the field. */
    FIELD
  }

  /**
   * Returns whether {@code invocation} invokes a {@code @CreatesMustCallFor} method whose target,
   * viewpoint-adapted to the invocation, is {@code field} or an object through which {@code field}
   * is accessed. In the latter case, the invoked method might assign a new value to {@code field}.
   * For example, a method annotated as {@code @CreatesMustCallFor("this")} might assign a new value
   * to {@code this.f}. This method considers only {@code invocation} itself, not its operands.
   *
   * <p>The result is {@code FIELD} even if the method returns its receiver, as in {@code this.f =
   * this.f.resetAndReturnThis()}, which does not lose the object in {@code this.f}. The type of
   * such an invocation includes the methods called on the receiver before the reset, and the
   * assignment gives that type to the field. Accepting the assignment would hide a later failure to
   * satisfy the obligation that the reset creates.
   *
   * <p>The result does not depend on whether the method has a postcondition, such as
   * {@code @EnsuresCalledMethods}. The Called Methods transfer function discards a postcondition
   * about the object that the method resets, but retains one about a field of that object.
   *
   * @param invocation a method invocation that is the right-hand side of an assignment to {@code
   *     field}
   * @param field the left-hand side of the assignment
   * @param path the path to the assignment
   * @return what {@code invocation} resets; {@code FIELD} if it resets both {@code field} and an
   *     object through which {@code field} is accessed
   */
  private FieldReset resetOfField(
      MethodInvocationNode invocation, FieldAccessNode field, TreePath path) {
    ExecutableElement method = invocation.getTarget().getMethod();
    MustCallAnnotatedTypeFactory mcAtf = cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);
    List<String> targetStrings =
        RLCCalledMethodsVisitor.getCreatesMustCallForValues(method, mcAtf, cmAtf);
    if (targetStrings.isEmpty()) {
      return FieldReset.NONE;
    }

    FieldReset result = FieldReset.NONE;
    JavaExpression fieldExpr = fromNodeWithoutCasts(field, path);
    JavaExpression receiver = fromNodeWithoutCasts(invocation.getTarget().getReceiver(), path);
    List<JavaExpression> arguments =
        CollectionsP.mapList(
            (Node argument) -> fromNodeWithoutCasts(argument, path), invocation.getArguments());
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
    // If the receiver is a `this` whose class declares the method, then a qualified `Outer.this` in
    // the method's annotation denotes the same object as `Outer.this` does at the invocation.  If
    // the receiver's class inherits the method, then the annotation's `Outer.this` might be the
    // `this` of an enclosing class that is a subclass of `Outer`.
    boolean receiverClassDeclaresMethod =
        receiver instanceof ThisReference
            && Objects.equals(TypesUtils.getTypeElement(receiver.getType()), declaringClass);
    for (String targetString : targetStrings) {
      JavaExpression target;
      try {
        target = StringToJavaExpression.atMethodDecl(targetString, method, checker);
      } catch (JavaExpressionParseException e) {
        // Do not issue an error here, because it would be a duplicate of the one that
        // CreatesMustCallForToJavaExpression issues.
        continue;
      }
      if (target instanceof SuperReference) {
        // CreatesMustCallForToJavaExpression issues an error.
        continue;
      }
      // A qualified `Outer.this` denotes an enclosing object of the receiver of the invocation, but
      // viewpoint adaptation would replace it by the receiver itself.  So, retain it, and
      // conservatively assume that it is the same object as any `this`, or any other expression
      // such as a local variable, that it might be.
      ThisReference targetThis = target.containedOfClass(ThisReference.class);
      boolean isOuterThis =
          targetThis != null
              && !Objects.equals(TypesUtils.getTypeElement(targetThis.getType()), declaringClass);
      if (isOuterThis && !mightBeEnclosingObject(fieldExpr, receiver, path)) {
        continue;
      }
      JavaExpression adaptedTarget =
          isOuterThis
              ? ViewpointAdaptJavaExpression.viewpointAdapt(target, arguments)
              : ViewpointAdaptJavaExpression.viewpointAdapt(target, receiver, arguments);
      boolean permitSubclass = isOuterThis && !receiverClassDeclaresMethod;
      // Compare the target to the field, such as `this.f.g`.
      if (areSameField(adaptedTarget, fieldExpr, isOuterThis, permitSubclass)) {
        return FieldReset.FIELD;
      }
      // Compare the target to each object through which the field is accessed, such as `this.f` and
      // `this`.  Resetting such an object might assign a new value to the field.
      JavaExpression accessed = fieldExpr;
      while (accessed instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
        accessed = fieldAccess.getReceiver();
        if (areSameField(adaptedTarget, accessed, isOuterThis, permitSubclass)) {
          result = FieldReset.CONTAINING_OBJECT;
          break;
        }
      }
    }
    return result;
  }

  /**
   * Converts a node to the JavaExpression that a store uses for it, ignoring casts of the node and
   * of the receivers within it. A store uses the result of {@link JavaExpression#fromNode}, which
   * converts a qualified {@code super}, as in {@code Outer.super.f}, to a {@link FieldAccess}. So,
   * unlike {@link #fromNodeWithoutCasts}, this method does not convert a qualified {@code super} to
   * a {@code this} reference: the store would have no value for the resulting expression.
   *
   * @param node a node
   * @return the JavaExpression that a store uses for {@code node}
   */
  private static JavaExpression storeExpression(Node node) {
    node = NodeUtils.removeCasts(node);
    if (node instanceof FieldAccessNode fan
        && !fan.isStatic()
        && !(fan.getReceiver() instanceof ClassNameNode)) {
      return new FieldAccess(storeExpression(fan.getReceiver()), fan);
    }
    return JavaExpression.fromNode(node);
  }

  /**
   * Converts a node to a JavaExpression, ignoring casts of the node and of the receivers within it.
   * {@link JavaExpression#fromNode} converts a cast to {@link Unknown}, but a cast does not change
   * which object an expression denotes. If the node or a receiver within it is a (possibly
   * qualified) {@code this} or {@code super}, it becomes a {@code this} reference whose type is the
   * class whose {@code this} it denotes.
   *
   * @param node a node
   * @param path a path to code in the class body that contains {@code node}
   * @return the JavaExpression for {@code node}
   */
  private static JavaExpression fromNodeWithoutCasts(Node node, TreePath path) {
    node = NodeUtils.removeCasts(node);
    TypeElement thisClass = thisClassOfReceiver(node, path);
    if (thisClass != null) {
      return new ThisReference(thisClass.asType());
    }
    if (node instanceof FieldAccessNode fan
        && !fan.isStatic()
        && !(fan.getReceiver() instanceof ClassNameNode)) {
      return new FieldAccess(fromNodeWithoutCasts(fan.getReceiver(), path), fan);
    }
    return JavaExpression.fromNode(node);
  }

  /**
   * Returns true if the two expressions are the same, or if they might denote the same object
   * because {@code expr1} contains an enclosing object. Unlike {@link JavaExpression#equals}, this
   * method distinguishes {@code this.f} from {@code Outer.this.f}, by comparing the types of the
   * {@code this} references that are receivers of field accesses.
   *
   * @param expr1 an expression
   * @param expr2 an expression
   * @param isOuterThis if true, a {@code this} in {@code expr1} denotes an enclosing object of the
   *     receiver of an invocation, so it matches any expression other than a {@code this}, such as
   *     a local variable, whose type is the same as, a subtype of, or a supertype of its type,
   *     because they might denote the same object
   * @param permitSubclass if true, which enclosing object a {@code this} in {@code expr1} denotes
   *     is unknown, so it also matches a {@code this} whose type is so related to its type; if
   *     false, two {@code this} references match only if their classes are the same. It is true
   *     only if {@code isOuterThis} is true.
   * @return true if the two expressions are the same or might denote the same object
   */
  private boolean areSameField(
      JavaExpression expr1, JavaExpression expr2, boolean isOuterThis, boolean permitSubclass) {
    if (expr1 instanceof FieldAccess fa1 && expr2 instanceof FieldAccess fa2) {
      return fa1.getField().equals(fa2.getField())
          && (fa1.isStatic()
              || areSameField(fa1.getReceiver(), fa2.getReceiver(), isOuterThis, permitSubclass));
    }
    if (expr1 instanceof ThisReference
        && (permitSubclass || (isOuterThis && !(expr2 instanceof ThisReference)))) {
      Types types = cmAtf.getProcessingEnv().getTypeUtils();
      return TypesUtils.isErasedSubtype(expr1.getType(), expr2.getType(), types)
          || TypesUtils.isErasedSubtype(expr2.getType(), expr1.getType(), types);
    }
    return areSame(expr1, expr2);
  }

  /**
   * Issues an error at {@code enclosingMethod} unless it has an {@code @CreatesMustCallFor}
   * annotation whose target is the object whose field {@code node} assigns. The error is
   * "missing.creates.mustcall.for" if {@code enclosingMethod} has no {@code @CreatesMustCallFor}
   * annotation, and "incompatible.creates.mustcall.for" if each of its {@code @CreatesMustCallFor}
   * annotations targets some other object. If a lambda or a named class within {@code
   * enclosingMethod} encloses {@code node}, then the error is "missing.creates.mustcall.for",
   * because the lambda body, or an initializer of the named class, can run after the method
   * returns, outside the method's {@code @CreatesMustCallFor} contract (see {@link
   * #runsOnlyDuringEnclosingMethod}). It issues no error if {@code node} assigns a field of the
   * object under construction (see {@link #isUnderConstruction}), or if {@code
   * checker.shouldSkipUses} is true for the field.
   *
   * @param node an assignment node whose lhs is a non-final, owning field
   * @param enclosingMethod the MethodTree in which the re-assignment takes place
   * @param assignmentPath the path to the re-assignment
   */
  private void checkEnclosingMethodIsCreatesMustCallFor(
      AssignmentNode node, MethodTree enclosingMethod, TreePath assignmentPath) {
    Node lhs = node.getTarget();
    if (!(lhs instanceof FieldAccessNode lhsFan)) {
      return;
    }
    if (permitStaticOwning && lhsFan.getReceiver() instanceof ClassNameNode) {
      return;
    }

    Node receiver = lhsFan.getReceiver();
    // The class whose `this` the receiver denotes, or null if the receiver is not a (possibly
    // qualified) `this` or `super`.
    TypeElement receiverThisClass = thisClassOfReceiver(receiver, assignmentPath);
    if (isUnderConstruction(receiverThisClass, assignmentPath)) {
      // Constructors always create must-call obligations, so there is no need for them to
      // be annotated.
      return;
    }
    String receiverString = receiverAsString(lhsFan);
    @SuppressWarnings("nullness:assignment") // a method being compiled has an element
    @NonNull ExecutableElement enclosingMethodElt =
        TreeUtils.elementFromDeclaration(enclosingMethod);
    MustCallAnnotatedTypeFactory mcAtf = cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);

    // A lambda body, or an initializer of a named local class, can run after the method returns,
    // outside the method's @CreatesMustCallFor contract, so the contract does not cover an
    // assignment in one of them.
    List<String> cmcfValues =
        runsOnlyDuringEnclosingMethod(assignmentPath)
            ? RLCCalledMethodsVisitor.getCreatesMustCallForValues(enclosingMethodElt, mcAtf, cmAtf)
            : Collections.emptyList();

    if (cmcfValues.isEmpty()) {
      checker.countFailedObligation(lhsFan.getElement());
      if (!checker.shouldSkipUses(lhsFan.getElement())) {
        checker.reportError(
            enclosingMethod,
            "missing.creates.mustcall.for",
            enclosingMethodElt.getSimpleName().toString(),
            receiverString,
            lhsFan.getFieldName());
      }
      return;
    }

    List<String> checked = new ArrayList<>();
    for (String targetStrWithoutAdaptation : cmcfValues) {
      String targetStr;
      try {
        JavaExpression target =
            StringToJavaExpression.atMethodBody(
                targetStrWithoutAdaptation, enclosingMethod, checker);
        if (target instanceof ThisReference targetThis) {
          // A `ThisReference` prints as "this" even if it is qualified, as in "Outer.this", so
          // compare the classes whose objects the target and the receiver denote.
          if (receiverThisClass != null
              && Objects.equals(
                  receiverThisClass, TypesUtils.getTypeElement(targetThis.getType()))) {
            // This @CreatesMustCallFor annotation matches.
            return;
          }
          checked.add(targetStrWithoutAdaptation);
          continue;
        }
        if (target instanceof SuperReference
            && receiverThisClass != null
            && Objects.equals(receiverThisClass, innermostEnclosingClass(assignmentPath))) {
          // `CreatesMustCallForToJavaExpression` rejects a target of `super` at the declaration of
          // `enclosingMethod`, so matching it to the object that `super` denotes here avoids a
          // redundant error.
          return;
        }
        targetStr = target.toString();
      } catch (JavaExpressionParseException e) {
        // Do not report the error here; that would duplicate the one that
        // `CreatesMustCallForToJavaExpression` issues at the declaration of `enclosingMethod`,
        // which is being compiled.  Compare the unadapted string instead.
        targetStr = targetStrWithoutAdaptation;
      }
      if (targetStr.equals(receiverString)) {
        // This @CreatesMustCallFor annotation matches.
        return;
      }
      checked.add(targetStr);
    }
    checker.countFailedObligation(lhsFan.getElement());
    if (!checker.shouldSkipUses(lhsFan.getElement())) {
      checker.reportError(
          enclosingMethod,
          "incompatible.creates.mustcall.for",
          enclosingMethodElt.getSimpleName().toString(),
          receiverString,
          lhsFan.getFieldName(),
          String.join(", ", checked));
    }
  }

  /**
   * Returns true if the code at the leaf of {@code path} runs only while the innermost enclosing
   * method runs. That is the case if no lambda and no named class lies between the leaf and that
   * method. A lambda body can run after the method returns, and so can an initializer of a local
   * class that the method declares, since code can instantiate the local class later, as through a
   * constructor reference {@code Local::new}. A program instantiates an anonymous class where it
   * declares the class, so the initializers of an anonymous class run while the method runs.
   *
   * @param path a path
   * @return true if the code at the leaf of {@code path} runs only while the innermost enclosing
   *     method runs
   */
  private static boolean runsOnlyDuringEnclosingMethod(TreePath path) {
    for (TreePath p = path; p != null; p = p.getParentPath()) {
      Tree leaf = p.getLeaf();
      if (leaf instanceof MethodTree) {
        return true;
      }
      if (leaf instanceof LambdaExpressionTree) {
        return false;
      }
      if (leaf instanceof ClassTree) {
        TreePath parentPath = p.getParentPath();
        if (parentPath == null || !(parentPath.getLeaf() instanceof NewClassTree)) {
          // The class is not anonymous.
          return false;
        }
      }
    }
    return false;
  }

  /**
   * Returns the path to the given assignment. For an artificial assignment, as for a postfix
   * increment such as {@code f++}, returns the path to the source code construct, such as the
   * increment, which is the parent of the left-hand side.
   *
   * @param node an assignment
   * @return the path to the assignment, or to the source code construct that it implements
   */
  private TreePath pathToAssignment(AssignmentNode node) {
    TreePath path = cmAtf.getPath(node.getTree());
    if (path != null) {
      return path;
    }
    Tree lhsTree = node.getTarget().getTree();
    TreePath lhsPath = lhsTree == null ? null : cmAtf.getPath(lhsTree);
    if (lhsPath == null) {
      throw new BugInCF("no path to the left-hand side of " + node);
    }
    return lhsPath.getParentPath();
  }

  /**
   * Returns the class whose {@code this} the given receiver denotes, or null if the receiver is not
   * a {@code this} or {@code super}, qualified or not. An unqualified {@code super} denotes the
   * innermost enclosing object; an implicit {@code this} can denote an enclosing object, and its
   * type says which. A cast does not change the object that its operand denotes, so {@code ((C)
   * this)} denotes the object that {@code this} denotes.
   *
   * @param receiver the receiver of a field access
   * @param path the path to the field access
   * @return the class whose {@code this} {@code receiver} denotes, or null if {@code receiver} is
   *     not a {@code this} or {@code super}
   */
  public static @Nullable TypeElement thisClassOfReceiver(Node receiver, TreePath path) {
    receiver = NodeUtils.removeCasts(receiver);
    if (receiver instanceof SuperNode) {
      return innermostEnclosingClass(path);
    }
    return thisOrQualifiedThisClass(receiver);
  }

  /**
   * Returns the class whose {@code this} the given receiver denotes, or null if the receiver is not
   * a {@code this} (qualified or not) or a qualified {@code super}. Does not handle an unqualified
   * {@code super}.
   *
   * @param receiver the receiver of a field access
   * @return the class whose {@code this} {@code receiver} denotes, or null if {@code receiver} is
   *     not a {@code this} or a qualified {@code super}
   */
  private static @Nullable TypeElement thisOrQualifiedThisClass(Node receiver) {
    if (receiver instanceof ThisNode thisNode) {
      return TypesUtils.getTypeElement(thisNode.getType());
    }
    if (receiver instanceof FieldAccessNode receiverFan
        && receiverFan.getReceiver() instanceof ClassNameNode cnn
        && (receiverFan.getFieldName().equals("this")
            || receiverFan.getFieldName().equals("super"))) {
      // A qualified `this` or `super`, as in `Outer.this.f` or `Outer.super.f`.
      Element elt = cnn.getElement();
      return elt instanceof TypeElement typeElt ? typeElt : null;
    }
    return null;
  }

  /**
   * Returns the innermost class that encloses the leaf of {@code path}, or null if there is none.
   *
   * @param path a path
   * @return the innermost class that encloses the leaf of {@code path}, or null if there is none
   */
  private static @Nullable TypeElement innermostEnclosingClass(TreePath path) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(path);
    return enclosingClass == null ? null : TreeUtils.elementFromDeclaration(enclosingClass);
  }

  /**
   * Returns the standardized name of the receiver of {@code fieldAccessNode}. The name of the
   * object that {@code super} denotes is "this", and the name of the object that {@code
   * Outer.super} or {@code Outer.this} denotes is "Outer.this". A cast does not change which object
   * the receiver denotes, so the name of {@code ((C) this)} is "this".
   *
   * @param fieldAccessNode a field access node
   * @return the name of the object whose field is being accessed (the receiver), as a string
   */
  private String receiverAsString(FieldAccessNode fieldAccessNode) {
    Node receiver = NodeUtils.removeCasts(fieldAccessNode.getReceiver());
    if (receiver instanceof ThisNode || receiver instanceof SuperNode) {
      return "this";
    }
    if (receiver instanceof LocalVariableNode lvn) {
      return lvn.getName();
    }
    if (receiver instanceof ClassNameNode cnn) {
      return cnn.getElement().toString();
    }
    if (receiver instanceof FieldAccessNode receiverFan
        && receiverFan.getReceiver() instanceof ClassNameNode cnn
        && (receiverFan.getFieldName().equals("this")
            || receiverFan.getFieldName().equals("super"))) {
      // A qualified `this` or `super`, as in `Outer.this.f` or `Outer.super.f`.
      return cnn.getElement().getSimpleName() + ".this";
    }
    throw new TypeSystemError(
        "unexpected receiver of field assignment: " + receiver + " of type " + receiver.getClass());
  }

  /**
   * Finds the arguments passed in the {@code @MustCallAlias} positions for a call.
   *
   * @param callNode callNode representing the call; must be {@link MethodInvocationNode} or {@link
   *     ObjectCreationNode}
   * @return if {@code callNode} invokes a method with a {@code @MustCallAlias} annotation on some
   *     formal parameter(s) (or the receiver), returns the result of calling {@link
   *     #removeCastsAndGetTmpVarIfPresent(Node)} on the argument(s) passed in corresponding
   *     position(s). Otherwise, returns an empty List.
   */
  private List<Node> getMustCallAliasArgumentNodes(Node callNode) {
    Preconditions.checkArgument(
        callNode instanceof MethodInvocationNode || callNode instanceof ObjectCreationNode);
    List<Node> result = new ArrayList<>();
    ExecutableElement callee = getInvokedExecutable(callNode);
    if (!cmAtf.hasMustCallAlias(callee)) {
      return result;
    }

    List<Node> args = getArgumentsOfInvocation(callNode);
    List<? extends VariableElement> parameters = callee.getParameters();
    for (int i = 0; i < args.size(); i++) {
      if (cmAtf.hasMustCallAlias(parameters.get(i))) {
        result.add(removeCastsAndGetTmpVarIfPresent(args.get(i)));
      }
    }

    // If none of the parameters were @MustCallAlias, it must be the receiver
    if (result.isEmpty() && callNode instanceof MethodInvocationNode callMin) {
      result.add(removeCastsAndGetTmpVarIfPresent(callMin.getTarget().getReceiver()));
    }

    return result;
  }

  /**
   * If a temporary variable exists for node after typecasts have been removed, return it.
   * Otherwise, return node.
   *
   * @param node a node
   * @return either a tempvar for node's content sans typecasts, or node
   */
  /*package-private*/ Node removeCastsAndGetTmpVarIfPresent(Node node) {
    // TODO: Create temp vars for TypeCastNodes as well, so there is no need to explicitly
    // remove casts here.
    node = NodeUtils.removeCasts(node);
    return getTempVarOrNode(node);
  }

  /**
   * Returns the nodes representing the arguments of a method or constructor invocation from the
   * invocation node.
   *
   * @param node a MethodInvocation or ObjectCreation node
   * @return the arguments, in order
   */
  /*package-private*/ List<Node> getArgumentsOfInvocation(Node node) {
    if (node instanceof MethodInvocationNode invocationNode) {
      return invocationNode.getArguments();
    } else if (node instanceof ObjectCreationNode ocn) {
      return ocn.getArguments();
    } else {
      throw new TypeSystemError("unexpected node type " + node.getClass());
    }
  }

  /**
   * Returns the method or constructor that an invocation invokes. For the creation of an anonymous
   * class, the result is the super constructor, because the anonymous constructor's parameters do
   * not carry the super constructor's declaration annotations, such as {@code @Owning} and
   * {@code @MustCallAlias}.
   *
   * @param node a method invocation or object creation node
   * @return the method or constructor that {@code node} invokes
   */
  private ExecutableElement getInvokedExecutable(Node node) {
    if (node instanceof MethodInvocationNode invocationNode) {
      return invocationNode.getTarget().getMethod();
    } else if (node instanceof ObjectCreationNode ocn) {
      return TreeUtils.getSuperConstructor(ocn.getTree());
    } else {
      throw new TypeSystemError("unexpected node type " + node.getClass());
    }
  }

  /**
   * Returns the elements representing the formal parameters of a method or constructor, from an
   * invocation of that method or constructor. For the creation of an anonymous class, the result is
   * the parameters of the super constructor; see {@link #getInvokedExecutable}.
   *
   * <p>The i-th element of the result is the formal parameter for the i-th element of {@link
   * #getArgumentsOfInvocation}. A varargs parameter corresponds to the single array argument that
   * the CFG creates for it. The enclosing instance {@code outer} in {@code outer.new Inner(...)
   * {...}} is neither an argument nor a parameter. The two lists have the same length, except that
   * the implicit {@code super()} call in an enum constructor has no arguments, but its callee
   * {@code Enum(String, int)} has two parameters.
   *
   * @param node a method invocation or object creation node
   * @return a list of the declarations of the formal parameters of the method or constructor being
   *     invoked
   */
  /*package-private*/ List<? extends VariableElement> getParametersOfInvocation(Node node) {
    return getInvokedExecutable(node).getParameters();
  }

  /**
   * Is the return type of the invoked method one that should be tracked?
   *
   * @param node a method invocation
   * @return true iff the checker is in no-lightweight-ownership mode, or the method has a
   *     {@code @MustCallAlias} annotation, or (1) the method has a return type that needs to be
   *     tracked (i.e., it has a non-empty {@code @MustCall} obligation) and (2) the method
   *     declaration does not have a {@code @NotOwning} annotation
   */
  private boolean shouldTrackReturnType(MethodInvocationNode node) {
    if (noLightweightOwnership) {
      // Default to always transferring at return if not using LO, just like Eclipse does.
      return true;
    }
    MethodInvocationTree methodInvocationTree = node.getTree();
    ExecutableElement executableElement = TreeUtils.elementFromUse(methodInvocationTree);
    if (cmAtf.hasMustCallAlias(executableElement)) {
      // assume tracking is required
      return true;
    }
    TypeMirror type = ElementUtils.getType(executableElement);
    // void or primitive-returning methods are "not owning" by construction
    if (type.getKind() == TypeKind.VOID || type.getKind().isPrimitive()) {
      return false;
    }
    TypeElement typeElt = TypesUtils.getTypeElement(type);
    // no need to track if type has no possible @MustCall obligation
    if (typeElt != null
        && cmAtf.hasEmptyMustCallValue(typeElt)
        && cmAtf.hasEmptyMustCallValue(methodInvocationTree)) {
      return false;
    }
    // check for absence of @NotOwning annotation
    return !cmAtf.hasNotOwning(executableElement);
  }

  /**
   * Returns all successor blocks for some block, except for those corresponding to ignored
   * exception types. See {@link RLCCalledMethodsAnalysis#isIgnoredExceptionType(TypeMirror)}. Each
   * exceptional successor is paired with the type of exception that leads to it, for use in error
   * messages.
   *
   * @param block input block
   * @return the successor blocks, each paired with the type of exception for the CFG edge from
   *     block to it, or {@code null} if it is a non-exceptional successor
   */
  private Set<SuccessorAndExceptionType> getSuccessorsExceptIgnoredExceptions(Block block) {
    if (block.getType() == Block.BlockType.EXCEPTION_BLOCK) {
      ExceptionBlock excBlock = (ExceptionBlock) block;
      Set<SuccessorAndExceptionType> result = new LinkedHashSet<>();
      // regular successor
      Block regularSucc = excBlock.getSuccessor();
      if (regularSucc != null) {
        result.add(new SuccessorAndExceptionType(regularSucc, null));
      }
      // non-ignored exception successors
      Map<TypeMirror, Set<Block>> exceptionalSuccessors = excBlock.getExceptionalSuccessors();
      for (Map.Entry<TypeMirror, Set<Block>> entry : exceptionalSuccessors.entrySet()) {
        TypeMirror exceptionType = entry.getKey();
        if (!cmAtf.isIgnoredExceptionType(exceptionType)) {
          for (Block exSucc : entry.getValue()) {
            result.add(new SuccessorAndExceptionType(exSucc, exceptionType));
          }
        }
      }
      return result;
    } else {
      Set<SuccessorAndExceptionType> result = new LinkedHashSet<>();
      for (Block b : block.getSuccessors()) {
        result.add(new SuccessorAndExceptionType(b, null));
      }
      return result;
    }
  }

  /**
   * A successor block, and the type of exception that leads to it.
   *
   * @param successor a successor block
   * @param exceptionType the type of exception for the CFG edge to {@code successor}, or null if
   *     {@code successor} is a non-exceptional successor
   */
  private record SuccessorAndExceptionType(Block successor, @Nullable TypeMirror exceptionType) {}

  /**
   * Propagates a set of Obligations to successors, and performs consistency checks when variables
   * are going out of scope.
   *
   * <p>The basic algorithm loops over the successor blocks of the current block. For each
   * successor, two things happen:
   *
   * <p>First, it constructs an updated set of Obligations using {@code incomingObligations}, the
   * nodes in {@code currentBlock}, and the nature of the edge from {@code currentBlock} to the
   * successor. The edge can either be normal control flow or an exception. See
   *
   * <ul>
   *   <li>{@link #updateObligationsForAssignment(Set, AssignmentNode)}
   *   <li>{@link #updateObligationsForOwningReturn(Set, ControlFlowGraph, ReturnNode)}
   *   <li>{@link #updateObligationsForInvocation(Set, Node, TypeMirror)}
   * </ul>
   *
   * <p>Second, it checks every Obligation in obligations. If the successor is an exit block or all
   * of an Obligation's resource aliases might be going out of scope, then a consistency check
   * occurs (with two exceptions, both related to temporary variables that don't actually get
   * assigned; see code comments for details) and an error is issued if it fails. If the successor
   * is any other kind of block and there is information about at least one of the Obligation's
   * aliases in the successor store (i.e., the resource itself definitely does not go out of scope),
   * then the Obligation is passed forward to the successor ("propagated") with any definitely
   * out-of-scope aliases removed from its resource alias set.
   *
   * @param cfg the control flow graph
   * @param incomingObligations the Obligations for the current block
   * @param currentBlock the current block
   * @param visited a map from each state already added to the worklist to its version with the
   *     latest count keys
   * @param worklist current worklist
   */
  private void propagateObligationsToSuccessorBlocks(
      ControlFlowGraph cfg,
      Set<Obligation> incomingObligations,
      Block currentBlock,
      Map<BlockWithObligations, BlockWithObligations> visited,
      Deque<BlockWithObligations> worklist) {
    // For each successor block that isn't caused by an ignored exception type, this loop
    // computes the set of Obligations that should be propagated to it and then adds it to the
    // worklist if any of its resource aliases are still in scope in the successor block. If
    // none is, then the loop performs a consistency check for that Obligation.
    for (SuccessorAndExceptionType successorAndExceptionType :
        getSuccessorsExceptIgnoredExceptions(currentBlock)) {

      // A *mutable* set that eventually holds the set of dataflow facts to be propagated to
      // successor blocks. The set is initialized to the current dataflow facts and updated by
      // the methods invoked in the for loop below.
      Set<Obligation> obligations = new LinkedHashSet<>(incomingObligations);

      // PERFORMANCE NOTE: The computed changes to `obligations` are mostly the same for each
      // successor block, but can vary slightly depending on the exception type.  There might
      // be some opportunities for optimization in this mostly-redundant work.
      for (Node node : currentBlock.getNodes()) {
        if (node instanceof AssignmentNode an) {
          updateObligationsForAssignment(obligations, an);
        } else if (node instanceof ReturnNode rn) {
          updateObligationsForOwningReturn(obligations, cfg, rn);
        } else if (node instanceof MethodInvocationNode || node instanceof ObjectCreationNode) {
          updateObligationsForInvocation(
              obligations, node, successorAndExceptionType.exceptionType());
        }
        // All other types of nodes are ignored. This is safe, because other kinds of
        // nodes cannot create or modify the resource-alias sets that the algorithm is
        // tracking.
      }

      propagateObligationsToSuccessorBlock(
          obligations,
          currentBlock,
          successorAndExceptionType.successor(),
          successorAndExceptionType.exceptionType(),
          visited,
          worklist);
    }
  }

  /**
   * Helper for {@link #propagateObligationsToSuccessorBlocks(ControlFlowGraph, Set, Block, Map,
   * Deque)} that propagates obligations along a single edge.
   *
   * @param obligations the Obligations for the current block
   * @param currentBlock the current block
   * @param successor a successor of the current block
   * @param exceptionType the type of edge from {@code currentBlock} to {@code successor}: {@code
   *     null} for normal control flow, or a throwable type for exceptional control flow
   * @param visited a map from each state already added to the worklist to its version with the
   *     latest count keys
   * @param worklist current worklist
   */
  private void propagateObligationsToSuccessorBlock(
      Set<Obligation> obligations,
      Block currentBlock,
      Block successor,
      @Nullable TypeMirror exceptionType,
      Map<BlockWithObligations, BlockWithObligations> visited,
      Deque<BlockWithObligations> worklist) {
    List<Node> currentBlockNodes = currentBlock.getNodes();
    // successorObligations eventually contains the Obligations to propagate to successor.
    // The loop below mutates it.
    Set<Obligation> successorObligations = new LinkedHashSet<>();
    // A detailed reason to give in the case that the last resource alias of an Obligation
    // goes out of scope without a called-methods type that satisfies the corresponding
    // must-call obligation along the current control-flow edge. Computed here for
    // efficiency; used in the loop over the Obligations, below.
    String exitReasonForErrorMessage =
        exceptionType == null
            ?
            // Technically the variable may be going out of scope before the method
            // exit, but that doesn't seem to provide additional helpful
            // information.
            "regular method exit"
            : "possible exceptional exit due to "
                + ((ExceptionBlock) currentBlock).getNode().getTree()
                + " with exception type "
                + exceptionType;
    // Computed outside the Obligation loop for efficiency.
    AccumulationStore regularStoreOfSuccessor = cmAtf.getRegularStore(successor);
    // The CM and MC stores for the CFG edge from currentBlock to successor, when currentBlock has
    // no nodes.  Computed at most once, in the Obligation loop, and only if a consistency check
    // needs them.
    AccumulationStore cmStoreForEdgeFromEmptyBlock = null;
    CFStore mcStoreForEdgeFromEmptyBlock = null;
    for (Obligation obligation : obligations) {
      // This boolean is true if there is no evidence that the Obligation does not go out
      // of scope - that is, if there is definitely a resource alias that is in scope in
      // the successor.
      boolean obligationGoesOutOfScopeBeforeSuccessor = true;
      for (ResourceAlias resourceAlias : obligation.resourceAliases) {
        if (aliasInScopeInSuccessor(regularStoreOfSuccessor, resourceAlias)) {
          obligationGoesOutOfScopeBeforeSuccessor = false;
          break;
        }
      }
      // This check is to determine if this Obligation's resource aliases are definitely
      // going out of scope: if this is an exit block or there is no information about any
      // of them in the successor store, all aliases must be going out of scope and a
      // consistency check should occur.
      if (successor.getType() == BlockType.SPECIAL_BLOCK /* special blocks are exit blocks */
          || obligationGoesOutOfScopeBeforeSuccessor) {
        MustCallAnnotatedTypeFactory mcAtf =
            cmAtf.getTypeFactoryOfSubchecker(MustCallChecker.class);

        // If successor is an exceptional successor, and Obligation represents the
        // temporary variable for currentBlock's node, do not propagate or do a
        // consistency check, as in the exceptional case the "assignment" to the
        // temporary variable does not succeed.
        //
        // Note that this test cannot be "successor.getType() ==
        // BlockType.EXCEPTIONAL_BLOCK", because not every exceptional successor is an
        // exceptional block. For example, the successor might be a regular block
        // (containing a catch clause, for example), or a special block indicating an
        // exceptional exit. Nor can this test be "currentBlock.getType() ==
        // BlockType.EXCEPTIONAL_BLOCK", because some exception types are ignored.
        // Whether exceptionType is null captures the logic of both of these cases.
        if (exceptionType != null) {
          Node exceptionalNode = NodeUtils.removeCasts(((ExceptionBlock) currentBlock).getNode());
          LocalVariableNode tmpVarForExcNode = cmAtf.getTempVarForNode(exceptionalNode);
          if (tmpVarForExcNode != null
              && obligation.resourceAliases.size() == 1
              && obligation.canBeSatisfiedThrough(tmpVarForExcNode)) {
            continue;
          }
        }

        // At this point, a consistency check will definitely occur, unless the
        // obligation was derived from a MustCallAlias parameter. If it was, an error is
        // immediately issued, because such a parameter should not go out of scope
        // without its obligation being resolved some other way.
        if (obligation.derivedFromMustCallAlias()) {
          // MustCallAlias annotations only have meaning if the method returns
          // normally, so issue an error if and only if this exit is happening on a
          // normal exit path.
          if (exceptionType == null
              && obligation.whenToEnforce.contains(MethodExitKind.NORMAL_RETURN)) {
            obligation.countKeys.forEach(checker::countFailedObligation);
            Tree reportTree = obligation.resourceAliases.asList().get(0).tree;
            // The message is the same at every normal exit, so a second report at the same tree
            // would be a duplicate.
            if (reportedMustCallAliasOutOfScopeTrees.add(reportTree)) {
              checker.reportError(
                  reportTree, "mustcallalias.out.of.scope", exitReasonForErrorMessage);
            }
          }
          // Whether or not an error is issued, the check is now complete - there is
          // no further checking to do on a must-call-alias-derived obligation along
          // an exceptional path.
          continue;
        }

        // Which stores from the called-methods and must-call checkers are used in the
        // consistency check varies depending on the context.  Generally speaking, we would
        // like to use the store propagated along the CFG edge from currentBlock to
        // successor.  But, there are special cases to consider.  The rules are:
        // 1. if the current block has no nodes, it is either a ConditionalBlock or a
        //    SpecialBlock.  Use the CM store and the MC store for the CFG edge (see
        //    getStoreForEdgeFromEmptyBlock()).
        // 2. if the current block has one or more nodes, always use the CM store after
        //    the last node. To decide which MC store to use:
        //    2a. if the last node in the block is the invocation of an
        //        @CreatesMustCallFor method that might throw an exception, and the
        //        consistency check is for an exceptional path, use the MC store
        //        immediately before the method invocation, because the method threw an
        //        exception rather than finishing and therefore did not actually create
        //        any must-call obligation, so the MC store after might contain
        //        must-call obligations that do not need to be fulfilled along this
        //        path.
        //    2b. in all other cases, use the MC store from after the last node in
        //        the block.
        CFStore mcStore;
        AccumulationStore cmStore;
        if (currentBlockNodes.isEmpty() /* currentBlock is special or conditional */) {
          if (cmStoreForEdgeFromEmptyBlock == null) {
            cmStoreForEdgeFromEmptyBlock =
                getStoreForEdgeFromEmptyBlock(cmAtf, currentBlock, successor); // 1. (CM)
          }
          if (mcStoreForEdgeFromEmptyBlock == null) {
            mcStoreForEdgeFromEmptyBlock =
                getStoreForEdgeFromEmptyBlock(mcAtf, currentBlock, successor); // 1. (MC)
          }
          cmStore = cmStoreForEdgeFromEmptyBlock;
          mcStore = mcStoreForEdgeFromEmptyBlock;
        } else {
          // In this case, current block has at least one node.
          // Use the called-methods store immediately after the last node in
          // currentBlock.
          Node last = currentBlockNodes.get(currentBlockNodes.size() - 1); // 2. (CM)

          if (cmStoreAfter.containsKey(last)) {
            cmStore = cmStoreAfter.get(last);
          } else {
            cmStore = cmAtf.getStoreAfter(last);
            cmStoreAfter.put(last, cmStore);
          }
          // If this is an exceptional block, check the MC store beforehand to avoid
          // issuing an error about a call to a CreatesMustCallFor method that might
          // throw an exception. Otherwise, use the store after.
          if (exceptionType != null && isInvocationOfCreatesMustCallForMethod(last)) {
            mcStore = mcAtf.getStoreBefore(last); // 2a. (MC)
          } else {
            if (mcStoreAfter.containsKey(last)) {
              mcStore = mcStoreAfter.get(last);
            } else {
              mcStore = mcAtf.getStoreAfter(last); // 2b. (MC)
              mcStoreAfter.put(last, mcStore);
            }
          }
        }

        MethodExitKind exitKind =
            exceptionType == null ? MethodExitKind.NORMAL_RETURN : MethodExitKind.EXCEPTIONAL_EXIT;
        if (obligation.whenToEnforce.contains(exitKind)) {
          checkMustCall(obligation, cmStore, mcStore, exitReasonForErrorMessage);
        }
      } else {
        // In this case, there is info in the successor store about some alias in the
        // Obligation.
        // Handles the possibility that some resource in the Obligation may go out of
        // scope.
        Set<ResourceAlias> copyOfResourceAliases = new LinkedHashSet<>(obligation.resourceAliases);
        copyOfResourceAliases.removeIf(
            alias -> !aliasInScopeInSuccessor(regularStoreOfSuccessor, alias));
        addObligation(
            successorObligations,
            new Obligation(copyOfResourceAliases, obligation.whenToEnforce, obligation.countKeys));
      }
    }

    propagate(new BlockWithObligations(successor, successorObligations), visited, worklist);
  }

  /**
   * Returns the store that the given type factory's dataflow analysis propagates along the given
   * CFG edge. The source {@link Block} of the edge must contain no {@link Node}s.
   *
   * @param <V> the abstract value type of the analysis
   * @param <S> the store type of the analysis
   * @param atf a type factory, such as that of the Called Methods Checker or of the Must Call
   *     Checker
   * @param currentBlock source block of the CFG edge. Must contain no {@link Node}s.
   * @param successor target block of the CFG edge
   * @return the store that the dataflow analysis of {@code atf} propagates along the CFG edge
   */
  private static <V extends CFAbstractValue<V>, S extends CFAbstractStore<V, S>>
      S getStoreForEdgeFromEmptyBlock(
          GenericAnnotatedTypeFactory<V, S, ?, ?> atf, Block currentBlock, Block successor) {
    switch (currentBlock.getType()) {
      case CONDITIONAL_BLOCK -> {
        ConditionalBlock condBlock = (ConditionalBlock) currentBlock;
        if (condBlock.getThenSuccessor().equals(successor)) {
          return atf.getInput(currentBlock).getThenStore();
        } else if (condBlock.getElseSuccessor().equals(successor)) {
          return atf.getInput(currentBlock).getElseStore();
        } else {
          throw new BugInCF("successor not found");
        }
      }
      case SPECIAL_BLOCK -> {
        return atf.getRegularStore(currentBlock);
      }
      default -> throw new BugInCF("unexpected block type " + currentBlock.getType());
    }
  }

  /**
   * Returns true if {@code alias.reference} is definitely in scope in the successor store: that is,
   * there is a value for it in {@code successorStore}.
   *
   * @param successorStore the regular CalledMethods store of the successor block
   * @param alias the resource alias to check
   * @return true if the variable is definitely in scope for the purposes of the consistency
   *     checking algorithm in the successor block from which the store came
   */
  private boolean aliasInScopeInSuccessor(AccumulationStore successorStore, ResourceAlias alias) {
    return successorStore.getValue(alias.reference) != null;
  }

  /**
   * Returns true if node is a MethodInvocationNode of a method with a CreatesMustCallFor
   * annotation.
   *
   * @param node a node
   * @return true if node is a MethodInvocationNode of a method with a CreatesMustCallFor annotation
   */
  private boolean isInvocationOfCreatesMustCallForMethod(Node node) {
    if (!(node instanceof MethodInvocationNode miNode)) {
      return false;
    }
    return cmAtf.hasCreatesMustCallFor(miNode);
  }

  /**
   * Return the {@link Owning} formal parameters for the method corresponding to the given CFG.
   *
   * @param cfg the CFG
   * @return the owning formal parameters of the method that corresponds to the given cfg, or an
   *     empty set if the given CFG doesn't correspond to a method body
   */
  private Set<Obligation> computeOwningParameters(ControlFlowGraph cfg) {
    // TODO what about lambdas?
    if (cfg.getUnderlyingAST().getKind() == Kind.METHOD) {
      MethodTree method = ((UnderlyingAST.CFGMethod) cfg.getUnderlyingAST()).getMethod();
      Set<Obligation> result = new LinkedHashSet<>(1);
      for (VariableTree param : method.getParameters()) {
        VariableElement paramElement = TreeUtils.elementFromDeclaration(param);
        assert paramElement != null : "@AssumeAssertion(nullness): the method has been attributed";
        boolean hasMustCallAlias = cmAtf.hasMustCallAlias(paramElement);
        boolean declaredTypeHasMustCall = cmAtf.declaredTypeHasMustCall(param);
        if (hasMustCallAlias
            || (declaredTypeHasMustCall
                && !noLightweightOwnership
                && paramElement.getAnnotation(Owning.class) != null)) {
          ImmutableSet<Object> countKeys =
              declaredTypeHasMustCall
                  ? countFoundObligation(paramElement, paramElement.asType())
                  : NOT_COUNTED;
          result.add(
              new Obligation(
                  ImmutableSet.of(
                      new ResourceAlias(
                          new LocalVariable(paramElement), paramElement, param, hasMustCallAlias)),
                  Collections.singleton(MethodExitKind.NORMAL_RETURN),
                  countKeys));
        }
      }
      return result;
    }
    return Collections.emptySet();
  }

  /**
   * Returns true if there is some resource alias set <em>R</em> in {@code obligations} such that
   * <em>R</em> contains a {@link ResourceAlias} whose local variable is {@code var}.
   *
   * @param obligations the set of Obligations to search
   * @param var the local variable to look for
   * @return true iff there is a resource alias set in {@code obligations} that contains {@code var}
   */
  private static boolean varTrackedInObligations(
      Set<Obligation> obligations, LocalVariableNode var) {
    for (Obligation obligation : obligations) {
      if (obligation.canBeSatisfiedThrough(var)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Gets the Obligation whose resource alias set contains the given local variable, if one exists
   * in {@code obligations}.
   *
   * @param obligations a set of Obligations
   * @param node variable of interest
   * @return the Obligation in {@code obligations} whose resource alias set contains {@code node},
   *     or {@code null} if there is no such Obligation
   */
  /*package-private*/ static @Nullable Obligation getObligationForVar(
      Set<Obligation> obligations, LocalVariableNode node) {
    for (Obligation obligation : obligations) {
      if (obligation.canBeSatisfiedThrough(node)) {
        return obligation;
      }
    }
    return null;
  }

  /**
   * For the given Obligation, checks that at least one of its variables has its {@code @MustCall}
   * obligation satisfied, based on {@code @CalledMethods} and {@code @MustCall} types in the given
   * stores.
   *
   * @param obligation the Obligation
   * @param cmStore the called-methods store
   * @param mcStore the must-call store
   * @param outOfScopeReason if the {@code @MustCall} obligation is not satisfied, a useful
   *     explanation to include in the error message
   */
  private void checkMustCall(
      Obligation obligation, AccumulationStore cmStore, CFStore mcStore, String outOfScopeReason) {

    Map<ResourceAlias, List<String>> mustCallValues = obligation.getMustCallMethods(cmAtf, mcStore);

    // Optimization: if mustCallValues is null, always issue a warning (there is no way to
    // satisfy the check). A null mustCallValue occurs when the type is top
    // (@MustCallUnknown).
    if (mustCallValues == null) {
      obligation.countKeys.forEach(checker::countFailedObligation);
      // Report the error at the first alias' definition. This choice is arbitrary but
      // consistent.
      ResourceAlias firstAlias = obligation.resourceAliases.iterator().next();
      if (!reportedErrorAliases.contains(firstAlias)) {
        if (!checker.shouldSkipUses(TreeUtils.elementFromTree(firstAlias.tree))) {
          reportedErrorAliases.add(firstAlias);
          checker.reportError(
              firstAlias.tree,
              "required.method.not.known",
              firstAlias.stringForErrorMessage(),
              firstAlias.reference.getType().toString(),
              outOfScopeReason);
        }
      }
      return;
    }
    if (mustCallValues.isEmpty()) {
      throw new TypeSystemError("unexpected empty must-call values for obligation " + obligation);
    }

    boolean mustCallSatisfied = false;
    for (ResourceAlias alias : obligation.resourceAliases) {

      List<String> mustCallValuesForAlias = mustCallValues.get(alias);
      // optimization when there are no methods to call
      if (mustCallValuesForAlias.isEmpty()) {
        mustCallSatisfied = true;
        break;
      }

      // sometimes the store is null!  this looks like a bug in checker dataflow.
      // TODO track down and report the root-cause bug
      AccumulationValue cmValue = cmStore != null ? cmStore.getValue(alias.reference) : null;
      AnnotationMirror cmAnno = null;

      if (cmValue != null) { // When store contains the lhs
        if (cmValue.getAnnotations().contains(cmAtf.bottom)) {
          // A bottom value may also have accumulated values; they are irrelevant.
          cmAnno = cmAtf.bottom;
        } else {
          cmAnno = calledMethodsAnnotationOf(cmValue);
        }
      }
      if (cmAnno == null) {
        cmAnno = cmAtf.getAnnotatedType(alias.element).getAnnotationInHierarchy(cmAtf.top);
      }

      if (calledMethodsSatisfyMustCall(mustCallValuesForAlias, cmAnno)) {
        mustCallSatisfied = true;
        break;
      }
    }

    if (!mustCallSatisfied) {
      obligation.countKeys.forEach(checker::countFailedObligation);
      // Report the error at the first alias' definition. This choice is arbitrary but
      // consistent.
      ResourceAlias firstAlias = obligation.resourceAliases.iterator().next();
      if (!reportedErrorAliases.contains(firstAlias)) {
        if (!checker.shouldSkipUses(TreeUtils.elementFromTree(firstAlias.tree))) {
          reportedErrorAliases.add(firstAlias);
          checker.reportError(
              firstAlias.tree,
              "required.method.not.called",
              formatMissingMustCallMethods(mustCallValues.get(firstAlias)),
              firstAlias.stringForErrorMessage(),
              firstAlias.reference.getType().toString(),
              outOfScopeReason);
        }
      }
    }
  }

  /**
   * The key under which -AcountMustCall counts the Obligation that an invocation of a {@code
   * CreatesMustCallFor} method creates for one of the method's targets. See {@link
   * ResourceLeakChecker#countFoundObligation}.
   *
   * @param invocation the invocation of the {@code CreatesMustCallFor} method
   * @param target an expression from the method's {@code CreatesMustCallFor} annotation, at the
   *     invocation
   */
  private record CreatesMustCallForKey(Tree invocation, JavaExpression target) {}

  /** A marker that can appear in {@link Obligation#countKeys}. */
  private enum CountMarker {
    /**
     * Indicates that -AcountMustCall does not count the Obligation on some path. Unlike an empty
     * set of keys, this marker survives when analysis states combine their count keys, so the
     * result does not depend on the order in which the analysis processes states. It is never
     * recorded as a found obligation, so recording it as a failure has no effect.
     */
    UNCOUNTED
  }

  /** The count keys of an Obligation that -AcountMustCall does not count. */
  private static final ImmutableSet<Object> NOT_COUNTED = ImmutableSet.of(CountMarker.UNCOUNTED);

  /**
   * Returns the annotation in the Called Methods hierarchy that a store's value represents, for use
   * with {@link #calledMethodsSatisfyMustCall}. If the value has a set of accumulated values (see
   * {@link AccumulationValue#getAccumulatedValues()}), the result accounts for the set. A {@code
   * CalledMethodsPredicate} annotation, which the store holds after a method is called on a value
   * whose type is a predicate, is used as is, so that the result does not claim that other methods
   * have not been called.
   *
   * @param cmValue a value from a Called Methods store
   * @return the annotation that {@code cmValue} represents, or null if it has none
   */
  /*package-private*/ @Nullable AnnotationMirror calledMethodsAnnotationOf(
      AccumulationValue cmValue) {
    AnnotationMirror accumulatorAnno = null;
    AnnotationMirror predicateAnno = null;
    for (AnnotationMirror anno : cmValue.getAnnotations()) {
      if (AnnotationUtils.areSameByName(
          anno, "org.checkerframework.checker.calledmethods.qual.CalledMethods")) {
        accumulatorAnno = anno;
      } else if (AnnotationUtils.areSameByName(
          anno, "org.checkerframework.checker.calledmethods.qual.CalledMethodsPredicate")) {
        predicateAnno = anno;
      }
    }
    Set<String> accumulatedValues = cmValue.getAccumulatedValues();
    if (accumulatedValues != null) { // type variable or wildcard type, or a combination
      if (predicateAnno != null) {
        return cmAtf.accumulateIntoPredicate(predicateAnno, accumulatedValues);
      }
      return cmAtf.createCalledMethods(accumulatedValues.toArray(new String[0]));
    }
    return accumulatorAnno != null ? accumulatorAnno : predicateAnno;
  }

  /**
   * Do the called methods represented by the {@link CalledMethods} type {@code cmAnno} include all
   * the methods in {@code mustCallValues}?
   *
   * @param mustCallValues the strings representing the must-call obligations
   * @param cmAnno an annotation from the called-methods type hierarchy
   * @return true iff cmAnno is a subtype of a called-methods annotation with the same values as
   *     mustCallValues
   */
  /*package-private*/ boolean calledMethodsSatisfyMustCall(
      List<String> mustCallValues, AnnotationMirror cmAnno) {
    // Create this annotation and use a subtype test because there's no guarantee that
    // cmAnno is actually an instance of CalledMethods: it could be CMBottom or CMPredicate.
    AnnotationMirror cmAnnoForMustCallMethods =
        cmAtf.createCalledMethods(mustCallValues.toArray(new String[0]));
    return cmAtf.getQualifierHierarchy().isSubtypeQualifiersOnly(cmAnno, cmAnnoForMustCallMethods);
  }

  /**
   * Return a set containing the given key if -AcountMustCall counts the obligation, or {@link
   * #NOT_COUNTED} otherwise. See {@link ResourceLeakChecker#countFoundObligation}.
   *
   * @param key an object that identifies a must-call obligation, such as the element of the
   *     temporary variable for the invocation that creates it; see {@link Obligation#countKeys}
   * @param type the static type of the expression that holds the obligation when it is created
   * @return a set containing {@code key} if the obligation is counted (even if {@code key} was
   *     already recorded), or {@link #NOT_COUNTED} otherwise
   */
  private ImmutableSet<Object> countFoundObligation(Object key, TypeMirror type) {
    Object countKey = checker.countFoundObligation(key, type);
    return countKey == null ? NOT_COUNTED : ImmutableSet.of(countKey);
  }

  /**
   * Add the given Obligation to the given set. If the set already contains an equal Obligation,
   * replace that Obligation by one that also has the count keys of the given Obligation, so that
   * -AcountMustCall does not lose the keys of either one.
   *
   * @param obligations a set of Obligations, which this method side-effects
   * @param obligation the Obligation to add
   */
  private static void addObligation(Set<Obligation> obligations, Obligation obligation) {
    if (obligations.add(obligation)) {
      return;
    }
    Obligation old = getMatchingObligation(obligations, obligation);
    if (!old.countKeys.containsAll(obligation.countKeys)) {
      obligations.remove(old);
      obligations.add(old.combineCountKeys(obligation));
    }
  }

  /**
   * Return the Obligation in the given set equal to {@code target}. Such an Obligation must exist.
   *
   * @param obligations a set of Obligations
   * @param target the Obligation to look for
   * @return the Obligation in {@code obligations} equal to {@code target}
   * @throws BugInCF if {@code obligations} contains no Obligation equal to {@code target}
   */
  private static Obligation getMatchingObligation(Set<Obligation> obligations, Obligation target) {
    for (Obligation obligation : obligations) {
      if (obligation.equals(target)) {
        return obligation;
      }
    }
    throw new BugInCF("No Obligation equal to %s in %s", target, obligations);
  }

  /**
   * Add the given state to the worklist if no equal state has been added. If an equal state has
   * been added but lacks some of the given state's count keys, add instead a state whose
   * Obligations combine the count keys of the two states. Otherwise, do nothing.
   *
   * @param state a state reaching the successor block
   * @param visited a map from each state already added to the worklist to its version with the
   *     latest count keys
   * @param worklist the states that will be analyzed
   */
  private void propagate(
      BlockWithObligations state,
      Map<BlockWithObligations, BlockWithObligations> visited,
      Deque<BlockWithObligations> worklist) {
    BlockWithObligations previous = visited.get(state);
    if (previous != null) {
      if (!countMustCall) {
        return;
      }
      Map<Obligation, Obligation> previousObligations =
          new HashMap<>(MapsP.mapCapacity(previous.obligations));
      for (Obligation old : previous.obligations) {
        previousObligations.put(old, old);
      }
      Set<Obligation> combined = new LinkedHashSet<>(state.obligations.size());
      boolean hasNewKeys = false;
      for (Obligation obligation : state.obligations) {
        Obligation old = previousObligations.get(obligation);
        if (old == null) {
          throw new BugInCF("No Obligation equal to %s in %s", obligation, previous.obligations);
        }
        if (!old.countKeys.containsAll(obligation.countKeys)) {
          hasNewKeys = true;
        }
        combined.add(old.combineCountKeys(obligation));
      }
      if (!hasNewKeys) {
        return;
      }
      state = new BlockWithObligations(state.block, combined);
    }
    visited.put(state, state);
    worklist.add(state);
  }

  /**
   * Formats a list of must-call method names to be printed in an error message.
   *
   * @param mustCallVal the list of must-call strings
   * @return a formatted string
   */
  public static String formatMissingMustCallMethods(List<String> mustCallVal) {
    int size = mustCallVal.size();
    if (size == 0) {
      throw new TypeSystemError("empty mustCallVal " + mustCallVal);
    } else if (size == 1) {
      return "method " + mustCallVal.get(0);
    } else {
      return "methods " + String.join(", ", mustCallVal);
    }
  }

  /**
   * A pair of a {@link Block} and a set of dataflow facts on entry to the block. Each dataflow fact
   * represents a set of resource aliases for some tracked resource. The analyzer's worklist
   * consists of BlockWithObligations objects, each representing the need to handle the set of
   * dataflow facts reaching the block during analysis.
   */
  /*package-private*/ static class BlockWithObligations {

    /** The block. */
    public final Block block;

    /** The dataflow facts. */
    public final ImmutableSet<Obligation> obligations;

    /**
     * Create a new BlockWithObligations from a block and a set of dataflow facts.
     *
     * @param b the block
     * @param obligations the set of incoming Obligations at the start of the block (can be the
     *     empty set)
     */
    public BlockWithObligations(Block b, Set<Obligation> obligations) {
      this.block = b;
      this.obligations = ImmutableSet.copyOf(obligations);
    }

    @Override
    public boolean equals(@Nullable Object o) {
      if (this == o) {
        return true;
      }
      if (o == null || getClass() != o.getClass()) {
        return false;
      }
      BlockWithObligations that = (BlockWithObligations) o;
      return block.equals(that.block) && obligations.equals(that.obligations);
    }

    @Override
    public int hashCode() {
      return Objects.hash(block, obligations);
    }

    @Override
    public String toString() {
      return String.format(
          "BWO{%s %d, %d obligations %d}",
          block.getType(), block.getUid(), obligations.size(), obligations.hashCode());
    }

    /**
     * Returns a printed representation of a collection of BlockWithObligations. If a
     * BlockWithObligations appears multiple times in the collection, it is printed more succinctly
     * after the first time.
     *
     * @param bwos a collection of BlockWithObligations, to format
     * @return a printed representation of a collection of BlockWithObligations
     */
    public static String collectionToString(Collection<BlockWithObligations> bwos) {
      List<Block> blocksWithDuplicates = new ArrayList<>();
      for (BlockWithObligations bwo : bwos) {
        blocksWithDuplicates.add(bwo.block);
      }
      Collection<Block> duplicateBlocks = CollectionsP.duplicates(blocksWithDuplicates);
      StringJoiner result = new StringJoiner(", ", "BWOs[", "]");
      for (BlockWithObligations bwo : bwos) {
        ImmutableSet<Obligation> obligations = bwo.obligations;
        if (duplicateBlocks.contains(bwo.block)) {
          result.add(
              String.format(
                  "BWO{%s %d, %d obligations %s}",
                  bwo.block.getType(), bwo.block.getUid(), obligations.size(), obligations));
        } else {
          result.add(
              String.format(
                  "BWO{%s %d, %d obligations}",
                  bwo.block.getType(), bwo.block.getUid(), obligations.size()));
        }
      }
      return result.toString();
    }
  }
}
