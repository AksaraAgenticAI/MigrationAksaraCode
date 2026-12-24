package forge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles;
import org.jetbrains.kotlin.cli.CompilerConfigurationCreationKt;
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.com.intellij.openapi.Disposable;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.com.intellij.psi.PsiErrorElement;
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.*;

public final class KotlinAst {
    private static final Pattern SOURCE = Pattern.compile(
        "android-native/(?:app|engine/[^/]+)/src/(?:main|cortex)/.*\\.kt");
    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='"'||c=='\\') b.append('\\').append(c);
            else if(c<32||Character.isSurrogate(c)) b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
    private static String git(Path root, String... args) throws Exception {
        List<String> cmd=new ArrayList<>(List.of("git"));
        cmd.addAll(Arrays.asList(args));
        Process p=new ProcessBuilder(cmd).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String output=new String(p.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
        if(p.waitFor()!=0) throw new IOException("git failed: "+args[0]);
        return output;
    }
    private static String analyze(KtFile file,String path) {
        String pkg=file.getPackageFqName().asString();
        List<String> declarations=new ArrayList<>(),calls=new ArrayList<>();
        for(KtNamedDeclaration d:PsiTreeUtil.collectElementsOfType(file,KtNamedDeclaration.class)) {
            if(d.getName()==null) continue;
            if(!(d instanceof KtNamedFunction || d instanceof KtClassOrObject || d instanceof KtTypeAlias || d instanceof KtProperty)) continue;
            // Only names and offsets, never source text, literals or arguments.
            String details="";
            if(d instanceof KtNamedFunction) {
                KtNamedFunction fn=(KtNamedFunction)d;
                int branches=0;
                for(KtExpression e:PsiTreeUtil.collectElementsOfType(fn,KtExpression.class)) {
                    if(PsiTreeUtil.getParentOfType(e,KtNamedFunction.class,true)!=fn) continue;
                    if(e instanceof KtIfExpression || e instanceof KtWhenExpression || e instanceof KtLoopExpression || e instanceof KtTryExpression) branches++;
                }
                details=",\"endOffset\":"+fn.getTextRange().getEndOffset()+",\"startOffset\":"+fn.getTextRange().getStartOffset()+",\"branchSites\":"+branches;
            }
            declarations.add("{\"name\":"+quote(d.getName())+",\"kind\":"+quote(d.getClass().getSimpleName())+",\"offset\":"+d.getTextOffset()+details+"}");
        }
        for(KtCallExpression c:PsiTreeUtil.collectElementsOfType(file,KtCallExpression.class)) {
            KtExpression callee=c.getCalleeExpression();
            if(!(callee instanceof KtNameReferenceExpression)) continue;
            KtNamedFunction owner=PsiTreeUtil.getParentOfType(c,KtNamedFunction.class,true);
            calls.add("{\"callee\":"+quote(((KtNameReferenceExpression)callee).getReferencedName())+
                ",\"owner\":"+(owner==null||owner.getName()==null?"null":quote(owner.getName()))+",\"ownerOffset\":"+(owner==null||owner.getName()==null?"null":Integer.toString(owner.getTextOffset()))+",\"offset\":"+c.getTextOffset()+"}");
        }
        int syntaxErrors=PsiTreeUtil.collectElementsOfType(file,PsiErrorElement.class).size();
        return "{\"path\":"+quote(path)+",\"package\":"+quote(pkg)+",\"syntaxErrors\":"+syntaxErrors+
            ",\"declarations\":["+String.join(",",declarations)+"],\"callSites\":["+String.join(",",calls)+"]}";
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("repository root and output file required");
        Path root=Path.of(args[0]).toRealPath(),out=Path.of(args[1]).toAbsolutePath();
        String commit=git(root,"rev-parse","HEAD").trim();
        // Read source bytes from the exact commit, not the working directory.
        String[] entries=git(root,"ls-tree","-r","--name-only","-z",commit).split("\u0000");
        Disposable disposable=Disposer.newDisposable();
        try {
            CompilerConfiguration configuration=new CompilerConfiguration();
            CompilerConfigurationCreationKt.registerExtensionStorage(configuration);
            KotlinCoreEnvironment env=KotlinCoreEnvironment.createForProduction(disposable,configuration,EnvironmentConfigFiles.JVM_CONFIG_FILES);
            KtPsiFactory factory=new KtPsiFactory(env.getProject(),false);
            String fixture=analyze(factory.createFile("Fixture.kt","package fixture\nclass Thing { fun nested() { other() } }\nfun other() {}"),"fixture");
            if(!fixture.contains("\"callee\":\"other\"")||!fixture.contains("\"owner\":\"nested\"")||!fixture.contains("\"syntaxErrors\":0"))
                throw new IllegalStateException("PSI fixture failed");
            Files.createDirectories(out.getParent());
            int count=0;
            try(BufferedWriter writer=Files.newBufferedWriter(out,StandardCharsets.UTF_8)) {
                writer.write("{\"commit\":"+quote(commit)+",\"parser\":\"Kotlin PSI 2.4.21\",\"limitations\":\"Syntax tree only; call sites are unresolved names, not compiler-resolved call graph. Offsets are UTF-16. No literals or source bodies.\"}");
                writer.newLine();
                for(String p:entries) {
                    if(!SOURCE.matcher(p).matches()) continue;
                    String source=git(root,"show",commit+":"+p);
                    writer.write(analyze(factory.createFile(Path.of(p).getFileName().toString(),source),p));
                    writer.newLine();count++;
                }
            }
            if(count==0)throw new IllegalStateException("no Kotlin files parsed");
            System.out.println("Forge parsed "+count+" Kotlin source files at "+commit);
        }finally { Disposer.dispose(disposable); }
    }
}
