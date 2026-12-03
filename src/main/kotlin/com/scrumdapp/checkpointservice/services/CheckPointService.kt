package com.scrumdapp.checkpointservice.services

import com.scrumdapp.checkpointservice.dto.CheckpointPatchDto
import com.scrumdapp.checkpointservice.dto.CheckpointResponseDto
import com.scrumdapp.checkpointservice.entities.CheckpointSession
import com.scrumdapp.checkpointservice.errors.BadRequestException
import com.scrumdapp.checkpointservice.errors.ForbiddenException
import com.scrumdapp.checkpointservice.mappers.applyPatch
import com.scrumdapp.checkpointservice.mappers.toDto
import com.scrumdapp.checkpointservice.repository.CheckpointRepository
import com.scrumdapp.pkgs.kafka.KafkaService
import com.scrumdapp.pkgs.kafka.messages.checkpoints.CheckpointUpdatedV1
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

@Service
class CheckPointService(
    private val kafkaService: KafkaService,
    private val checkpointRepository: CheckpointRepository,
) {

    fun upsertCheckpoint(groupId: Long, dto: CheckpointPatchDto, ownId: Long): CheckpointResponseDto {

        val sessionId = dto.sessionId
        val checkpoints = checkpointRepository.findUserCheckpoint(sessionId, groupId, dto.userId)

        if (checkpoints.isEmpty()) {
            throw BadRequestException(message = "Could not find checkpoint")
        }

        var checkpoint = checkpoints.first()

        if (!checkSessionAge(checkpoint.checkpointSession)) {
            throw BadRequestException(message = "Checkpoint with id $sessionId has expired")
        }

        if (checkpoint.checkpointSession.groupUserId != ownId && dto.userId != ownId) {
            throw ForbiddenException(message = "Only the owner of a session can alter other users checkpoints")
        }

        checkpoint = checkpointRepository.save(checkpoint.applyPatch(dto))

        kafkaService.send(CheckpointUpdatedV1(
            checkpoint.id,
            checkpoint.checkpointSession.id,
            checkpoint.checkpointSession.groupId,
            checkpoint.checkpointSession.groupUserId,
            checkpoint.presence,
            checkpoint.stars,
            checkpoint.comment,
            checkpoint.impediment
        ))

        return checkpoint.toDto()
    }

    fun findAllBySessionId(sessionId: Long, groupId: Long): List<CheckpointResponseDto> {
        val checkpoints = checkpointRepository.findAllByCheckpointSessionId(sessionId)

        if (checkpoints.isEmpty()) return checkpoints.map { it.toDto() }
        if (checkpoints[0].checkpointSession.groupId != groupId) throw ForbiddenException()
        return checkpoints.map { it.toDto() }
    }

    private fun checkSessionAge(session: CheckpointSession): Boolean {
        if (session.createdDate != LocalDate.now()) return false
        val endTime = session.startTime.plusMinutes(session.durationMinutes.toLong())
        return Duration.between(LocalTime.now(), endTime).toMillis() > 0
    }
}