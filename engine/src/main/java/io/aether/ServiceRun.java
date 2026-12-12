package io.aether;

import io.aether.sdk.ServiceAdapter;
import static io.aether.sdk.ServiceAdapter.Outcome;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One isolated service process and database per history. */
final class ServiceRun {
    record Event(int ordinal,String action,ServiceAdapter.Observation observed) {}
    record Result(String runId,String rule,String execution,Outcome verdict,List<Event> events,String detail) {
        int code(){
            return switch(execution) {
                case "INTERRUPTED" -> 130;
                case "ENV_ERROR" -> 30;
                default -> switch(verdict){case SATISFIED -> 0;case VIOLATED -> 10;default -> 40;};
            };
        }
        List<String> actions(){return events.stream().map(Event::action).toList();}
        String signature(){
            if(verdict!=Outcome.VIOLATED) return "";
            var last=events.getLast().observed();
            // Per-run database identifiers vary. The action prefix identifies the fixture's logical object.
            return rule+"|"+last.logicalObject()+"|"+last.phase()+"|"+last.expected()+"|"+last.actual();
        }
    }
    @FunctionalInterface interface Next {String choose(List<String> enabled,List<Event> history);}

    static Result run(ServiceProject project,String mode,long deadline,int depth,Next next) {
        return run(project,mode,deadline,depth,next,event->{});
    }
    @FunctionalInterface interface Recorder {void append(Event event)throws Exception;}
    static Result run(ServiceProject project,String mode,long deadline,int depth,Next next,Recorder recorder) {
        String runId=UUID.randomUUID().toString(),rule=project.settings.rule();
        List<Event> history=new ArrayList<>();
        try(var lifecycle=new ServiceSession(project,mode,deadline,runId)){
            var session=lifecycle.session();
                while(history.size()<depth){
                    if(Thread.interrupted())throw new InterruptedException();
                    if(System.nanoTime()>=deadline)throw new TimeoutException();
                    var enabled=List.copyOf(session.enabled());
                    if(enabled.size()!=new HashSet<>(enabled).size())throw new IllegalStateException("Duplicate action");
                    String action=next.choose(enabled,List.copyOf(history));
                    if(action==null || !enabled.contains(action))break;
                    var value=Objects.requireNonNull(session.apply(action));
                    var event=new Event(history.size()+1,action,value);
                    recorder.append(event);history.add(event);
                    if(value.outcome()!=Outcome.PENDING)
                        return new Result(runId,rule,"COMPLETED",value.outcome(),List.copyOf(history),"");
                }
                return new Result(runId,rule,"INCOMPLETE",Outcome.UNKNOWN,List.copyOf(history),"Required observation absent");
        } catch(InterruptedException e){Thread.currentThread().interrupt();return new Result(runId,rule,"INTERRUPTED",Outcome.UNKNOWN,history,"Interrupted");}
        catch(Exception e){return new Result(runId,rule,"ENV_ERROR",Outcome.UNKNOWN,List.copyOf(history),e.getClass().getSimpleName());}
    }
    static Result replay(ServiceProject p,String mode,long deadline,List<String> actions) {
        var result=run(p,mode,deadline,actions.size(),(enabled,h)->actions.get(h.size()));
        if(result.code()!=30 && result.code()!=130 && !result.actions().equals(actions))
            return new Result(result.runId(),result.rule(),"INVALID_REPLAY",Outcome.UNKNOWN,result.events(),"Required action absent");
        return result;
    }
}
