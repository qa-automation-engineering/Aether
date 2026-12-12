package io.aether;
import static io.aether.Scenario.*;
import static io.aether.Scenario.Step.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
class EngineTest {
    @TempDir Path dir;
    private static Scenario simulated(boolean bad){
        return new Scenario(){
            String title="Draft";int generation=1;
            public Observation apply(Step s){return switch(s){
                case NOTE->new Observation(s,"note","","");
                case PUBLISH->{title="Published";yield new Observation(s,"acknowledged",title,title);}
                case RESTART->{generation++;if(bad)title="Draft";yield new Observation(s,"process-replaced","old","new"+generation);}
                case READ->new Observation(s,"read-back","Published",title);
            };}
            public void close(){}
        };
    }
    @Test void absentFaultIsUnknown(){assertEquals("UNKNOWN",Engine.replay(Engine.recipe(List.of(PUBLISH,READ)),()->simulated(false)).verdict());}
    @Test void absentRuleCheckIsUnknown(){assertEquals("INVALID_REPLAY",Engine.replay(Engine.recipe(List.of(PUBLISH,RESTART)),()->simulated(true)).execution());}
    @Test void failedOracleIsNotPass(){var r=Engine.replay(Engine.recipe(List.of(READ)),()->{throw new java.io.IOException("observer offline");});assertEquals("ENV_ERROR",r.execution());assertEquals("UNKNOWN",r.verdict());}
    @Test void shrinkingDropsIndependentNote(){assertEquals(List.of(PUBLISH,RESTART,READ),Engine.minimize(Engine.recipe(List.of(NOTE,PUBLISH,RESTART,READ)),()->simulated(true)).steps());}
    @Test void corruptBundleIsRejected()throws Exception{
        var recipe=Engine.recipe(List.of(PUBLISH,RESTART,READ));Path p=dir.resolve("fixture");
        Bundle.save(p,recipe,Engine.replay(recipe,()->simulated(true)));
        assertEquals(recipe,Bundle.load(p));
        assertThrows(FileAlreadyExistsException.class,()->Bundle.save(p,recipe,Engine.replay(recipe,()->simulated(true))));
        Files.writeString(p.resolve("fixture.json"),"changed");
        assertThrows(IllegalArgumentException.class,()->Bundle.load(p));
    }
    @Test void invalidVersionAndNonCanonicalFilesAreRejected()throws Exception{
        assertThrows(IllegalArgumentException.class,()->new Recipe(5,"wrong",List.of()));
        Files.writeString(dir.resolve("manifest.json"),"{\"schemaVersion\":1,\"caseId\":\"a\",\"rule\":\"r\",\"files\":{\"../x\":\"z\"}}");
        assertThrows(IllegalArgumentException.class,()->Bundle.load(dir));
    }
    @Test void seedOrderAndEnumeration(){assertEquals(Engine.plans(17,false),Engine.plans(17,false));assertEquals(24,new HashSet<>(Engine.plans(17,true)).size());}
}
