package com.scrumdapp.checkpointservice.mappers

import com.scrumdapp.checkpointservice.entities.Checkpoint
import com.scrumdapp.checkpointservice.entities.CheckpointSession
import com.scrumdapp.pkgs.kafka.messages.checkpoints.CheckpointSessionCreatedV1
import com.scrumdapp.pkgs.kafka.messages.checkpoints.CheckpointUpdatedV1

sealed class MessageMappers {
    companion object {
        fun createCheckpointSessionCreatedV1(from: CheckpointSession): CheckpointSessionCreatedV1 {
            return CheckpointSessionCreatedV1(
                from.id,
                from.groupId,
                from.groupUserId,
                from.createdDate,
                from.startTime,
                from.durationMinutes,
                from.name!!
            )
        }

        fun createCheckpointUpdatedV1(from: Checkpoint): CheckpointUpdatedV1 {
            return CheckpointUpdatedV1(
                from.id,
                from.checkpointSession.id,
                from.checkpointSession.groupId,
                from.checkpointSession.groupUserId,
                from.presence,
                from.stars,
                from.comment,
                from.impediment
            )
        }
    }
}