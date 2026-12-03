package com.scrumdapp.checkpointservice.services

import com.scrumdapp.checkpointservice.dto.CheckpointSessionCreationDto
import com.scrumdapp.checkpointservice.dto.SessionDates
import com.scrumdapp.checkpointservice.dto.SessionDateResponseDto
import com.scrumdapp.checkpointservice.dto.SessionDatesRaw
import com.scrumdapp.checkpointservice.dto.SessionResponseDto
import com.scrumdapp.checkpointservice.entities.Checkpoint
import com.scrumdapp.checkpointservice.errors.BadRequestException
import com.scrumdapp.checkpointservice.groups.GroupRequestService
import com.scrumdapp.checkpointservice.mappers.toDto
import com.scrumdapp.checkpointservice.mappers.toEntity
import com.scrumdapp.checkpointservice.repository.CheckpointNamesRepository
import com.scrumdapp.checkpointservice.repository.CheckpointRepository
import com.scrumdapp.checkpointservice.repository.CheckpointSessionRepository
import com.scrumdapp.pkgs.kafka.KafkaService
import com.scrumdapp.pkgs.kafka.messages.checkpoints.CheckpointSessionCreatedV1
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@Service
class CheckpointSessionService(
    private val kafkaService: KafkaService,
    private val checkpointSessionRepository: CheckpointSessionRepository,
    private val checkpointRepository: CheckpointRepository,
    private val checkpointNamesRepository: CheckpointNamesRepository,
    private val groupRequestService: GroupRequestService,
) {

    fun getSessions(groupId: Long, date: LocalDate?): List<SessionResponseDto> {

        val sessions = if (date != null) {
            checkpointSessionRepository.findAllByGroupIdAndCreatedDate(groupId, date)
        } else {
            checkpointSessionRepository.findAllByGroupId(groupId)
        }
        val response = mutableListOf<SessionResponseDto>()
        for (session in sessions) {
            response.add(session.toDto())
        }

        return response.toList()
    }

    fun getActiveSessions(groupId: Long, date: LocalDate?): List<SessionResponseDto> {
        val sessions = if (date != null) {
            checkpointSessionRepository.findAllByGroupIdAndCreatedDate(groupId, date)
        } else {
            checkpointSessionRepository.findAllByGroupId(groupId)
        }

        val filteredSessions = sessions.filter {
            val now = LocalTime.now()
            val endTime = it.startTime.plusMinutes(it.durationMinutes.toLong())
            now.isAfter(it.startTime) && now.isBefore(endTime)
        }

        val response = mutableListOf<SessionResponseDto>()
        for (session in filteredSessions) {
            response.add(session.toDto())
        }

        return response.toList()
    }

    fun getRecentSessions(groupId: Long, limit: Int): SessionDateResponseDto {
        val sessions = checkpointSessionRepository.findRecentSessionDates(LocalDate.now(), groupId, limit)

        return convertToSessionDates(sessions)
    }

    fun getRecentCalendarSessions(groupId: Long, month: YearMonth, limit: Int): SessionDateResponseDto {
        val firstOfMonth = month.atDay(1)
        val lastOfMonth = month.atEndOfMonth()

        val calendarStart = firstOfMonth.minusDays((firstOfMonth.dayOfWeek.value - 1).toLong())
        val calendarEnd = lastOfMonth.plusDays((7 - lastOfMonth.dayOfWeek.value).toLong())

        val sessions = checkpointSessionRepository.findSessionDatesBetweenDates(calendarStart, calendarEnd, groupId, limit)

        return convertToSessionDates(sessions)
    }


    fun getSession(groupId: Long, id: Long): SessionResponseDto? {
        val session = checkpointSessionRepository.findByIdAndGroupId(id, groupId) ?: throw BadRequestException(message = "Checkpoint with id $id not found")

        return session.toDto()
    }
    fun getSessionsBetweenDates(groupId: Long, startDate: LocalDate, endDate: LocalDate): List<SessionResponseDto> {
        val sessions = checkpointSessionRepository.findAllByGroupIdAndCreatedDateBetween(groupId, startDate, endDate)
        val response = mutableListOf<SessionResponseDto>()
        for (session in sessions) {
            response.add(session.toDto())
        }
        return response.toList()
    }

    fun getMonthsWithSessions(groupId: Long): List<String> {
        val dates = checkpointSessionRepository.findMonthsWithSessions(groupId)

        return dates
            .map { YearMonth.from(it) }
            .distinct()
            .sorted()
            .map { it.toString() } // formats as "2026-01"
    }

    fun createSession(jwt: Jwt, groupId: Long, ownerId: Long, dto: CheckpointSessionCreationDto): SessionResponseDto {
        val checkpointSession = dto.toEntity(groupId, ownerId, dto.name)

        val checkpointNames = checkpointNamesRepository.findByGroupId(groupId)
        val listCheckpointNames = checkpointNames?.checkpoint_names ?: emptyList()
        if(!listCheckpointNames.contains(dto.name)) {
            throw BadRequestException(message = "Name is not valid")
        }

        val groupUsers = groupRequestService.getGroupUsers(jwt, groupId)
        val session = checkpointSessionRepository.save(checkpointSession)

        for (groupUser in groupUsers) {
            if (groupUser.is_ghost) continue
            checkpointRepository.save(Checkpoint(session, groupUser.user_id))
        }

        kafkaService.send(CheckpointSessionCreatedV1(
            session.id,
            session.groupId,
            session.groupUserId,
            session.createdDate,
            session.startTime,
            session.durationMinutes,
            session.name!!
        ))

        return session.toDto()
    }

    fun convertToSessionDates(sessions: List<SessionDatesRaw>): SessionDateResponseDto {
        val sessionMap = LinkedHashMap<LocalDate, MutableList<Long>>()
        for (s in sessions) {
            sessionMap.getOrPut(s.createdDate) { mutableListOf() }.add(s.id)
        }

        val sessionDates = sessionMap.map { (date, ids) -> SessionDates(date, ids) }

        return SessionDateResponseDto(
            sessions.minOfOrNull { t -> t.createdDate },
            sessions.maxOfOrNull { t -> t.createdDate },
            sessionDates
        )
    }

}