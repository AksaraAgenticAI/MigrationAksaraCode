package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.ConnectorSharingPolicy
import org.junit.Assert.*
import org.junit.Test

class ConnectorSharingPolicyTest{
    @Test fun automaticReusesOnlyAnApprovedCurrentRequest(){
        val p=ConnectorSharingPolicy
        assertEquals(ConnectorSharingPolicy.Decision.ASK,p.decision(ConnectorSharingPolicy.Mode.AUTOMATIC,false))
        assertEquals(ConnectorSharingPolicy.Decision.REUSE,p.decision(ConnectorSharingPolicy.Mode.AUTOMATIC,true))
    }
    @Test fun askAndLocalCannotBeBypassedByPriorApproval(){
        val p=ConnectorSharingPolicy
        for(approved in listOf(false,true)){
            assertEquals(ConnectorSharingPolicy.Decision.ASK,p.decision(ConnectorSharingPolicy.Mode.ASK,approved))
            assertEquals(ConnectorSharingPolicy.Decision.BLOCK,p.decision(ConnectorSharingPolicy.Mode.LOCAL,approved))
        }
    }
}
