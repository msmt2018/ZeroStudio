package com.zerostudio.idea.actions.compose.components

import com.zerostudio.idea.actions.core.model.ActionNodeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionToolbarLayoutPlannerTest {
    @Test fun allActionsRemainPrimaryWhenMeasuredWidthFits() {
        val result = ActionToolbarLayoutPlanner.plan(listOf(item("a",60), item("b",60)),124,48,4)
        assertEquals(listOf(id("a"),id("b")),result.primaryNodeIds)
        assertTrue(result.overflowNodeIds.isEmpty())
        assertFalse(result.requiresPrimaryScrolling)
    }

    @Test fun reservesTriggerAndUsesPriorityWithStableSourceOrder() {
        val result = ActionToolbarLayoutPlanner.plan(
            listOf(item("a",60,1),item("b",60,8),item("c",60,8)),180,40,4,
        )
        assertEquals(listOf(id("b"),id("c")),result.primaryNodeIds)
        assertEquals(listOf(id("a")),result.overflowNodeIds)
        assertEquals(168,result.totalAllocatedWidthPx)
    }

    @Test fun mandatoryActionsAreNeverMovedToOverflow() {
        val result = ActionToolbarLayoutPlanner.plan(
            listOf(item("mandatory",120,overflowable=false),item("optional",40)),100,40,4,
        )
        assertEquals(listOf(id("mandatory")),result.primaryNodeIds)
        assertEquals(listOf(id("optional")),result.overflowNodeIds)
        assertTrue(result.requiresPrimaryScrolling)
    }

    @Test fun zeroWidthMovesAllEligibleActionsIntoOverflow() {
        val result = ActionToolbarLayoutPlanner.plan(listOf(item("a",40),item("b",40)),0,40,4)
        assertTrue(result.primaryNodeIds.isEmpty())
        assertEquals(listOf(id("a"),id("b")),result.overflowNodeIds)
    }

    @Test(expected=IllegalArgumentException::class)
    fun duplicateNodeIdsAreRejected() {
        ActionToolbarLayoutPlanner.plan(listOf(item("same",30),item("same",40)),100,40,4)
    }

    private fun item(value:String,width:Int,priority:Int=0,overflowable:Boolean=true) =
        ActionToolbarItemMeasure(id(value),width,priority,overflowable)
    private fun id(value:String)=ActionNodeId("$value.node")
}
