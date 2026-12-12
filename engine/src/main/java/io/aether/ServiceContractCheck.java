package io.aether;

import io.aether.sdk.ServiceAdapter;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Verifies isolation and lifecycle through the same provider and harness used during search. */
final class ServiceContractCheck {
    static void verify(ServiceProject project,String mode,Path out)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(120);
        var proof=new LinkedHashMap<String,Object>();
        try(var one=new ServiceSession(project,mode,deadline,UUID.randomUUID().toString());
            var two=new ServiceSession(project,mode,deadline,UUID.randomUUID().toString())){
            var initial=List.copyOf(one.session().enabled());
            if(initial.isEmpty() || !initial.equals(two.session().enabled()))throw new IllegalStateException("Initial actions differ");
            long old=one.environment().processId();
            if(old==two.environment().processId())throw new IllegalStateException("Shared application process");
            try(var a=one.environment().observeDatabase();var b=two.environment().observeDatabase();
                var write=a.createStatement();var read=b.createStatement()){
                write.execute("create table aether_contract_marker(id integer)");
                try(var catalogs=b.getMetaData().getTables(null,b.getSchema(),"aether_contract_marker",null)){
                    if(catalogs.next())throw new IllegalStateException("Shared database state");
                }
            }
            one.reset();
            if(!initial.equals(one.session().enabled()) || one.environment().processId()==old)
                throw new IllegalStateException("Reset did not create a fresh application");
            try(var db=one.environment().observeDatabase();var tables=db.getMetaData().getTables(null,db.getSchema(),"aether_contract_marker",null)){
                if(tables.next())throw new IllegalStateException("Previous database state survived reset");
            }
            one.close();one.close();
            if(!two.session().enabled().equals(initial))throw new IllegalStateException("Closing one session affected its neighbor");
            proof.put("initialActions",initial);proof.put("isolated",true);proof.put("reset",true);proof.put("repeatClose",true);
        }
        var start=System.nanoTime();
        try(var expired=new ServiceSession(project,mode,start-1,UUID.randomUUID().toString())){
            throw new IllegalStateException("Expired deadline accepted");
        }catch(java.util.concurrent.TimeoutException expected){proof.put("expiredDeadlineRejected",true);}
        proof.put("adapterSha256",Bundle.digest(project.adapterJar));proof.put("adapter",project.settings.id());
        var stage=ServiceCase.stage(out);
        try{Bundle.JSON.writeValue(stage.resolve("contract.json").toFile(),proof);Files.move(stage,out.toAbsolutePath());}
        finally{ServiceCase.remove(stage);}
    }
}
