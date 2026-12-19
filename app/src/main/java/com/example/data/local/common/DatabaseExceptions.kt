package com.example.data.local.common

sealed class PosMawarDatabaseException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

class DuplicateParticipantException(
    message: String,
    val existingParticipantId: String,
) : PosMawarDatabaseException(message)

class DuplicateVisitException(
    message: String,
    val existingVisitId: String,
) : PosMawarDatabaseException(message)

class DuplicateRecordException(
    message: String,
) : PosMawarDatabaseException(message)

class EntityNotFoundException(
    message: String,
) : PosMawarDatabaseException(message)

class MigrationVerificationException(
    message: String,
    cause: Throwable? = null,
) : PosMawarDatabaseException(message, cause)
