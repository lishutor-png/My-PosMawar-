package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.PosMawarBorder
import com.example.ui.theme.PosMawarErrorContainer
import com.example.ui.theme.PosMawarErrorRed
import com.example.ui.theme.PosMawarLightBlue
import com.example.ui.theme.PosMawarNeutralContainer
import com.example.ui.theme.PosMawarNeutralText
import com.example.ui.theme.PosMawarOnSuccessContainer
import com.example.ui.theme.PosMawarOnWarningContainer
import com.example.ui.theme.PosMawarPrimaryBlue
import com.example.ui.theme.PosMawarSuccessContainer
import com.example.ui.theme.PosMawarWarningContainer
import com.example.ui.theme.PosMawarWarningOrange
import com.example.ui.theme.PosMawarWhite

enum class BadgeTone {
    DEMO,
    PRIMARY,
    ROSE,
    NEUTRAL,
    SUCCESS,
    ERROR,
    WARNING,
}

@Composable
fun PosMawarBadge(
    text: String,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
) {
    val (bgColor, fgColor) = when (tone) {
        BadgeTone.DEMO, BadgeTone.WARNING -> PosMawarWarningContainer to PosMawarOnWarningContainer
        BadgeTone.PRIMARY, BadgeTone.ROSE -> PosMawarLightBlue to PosMawarPrimaryBlue
        BadgeTone.NEUTRAL -> PosMawarNeutralContainer to PosMawarNeutralText
        BadgeTone.SUCCESS -> PosMawarSuccessContainer to PosMawarOnSuccessContainer
        BadgeTone.ERROR -> PosMawarErrorContainer to PosMawarErrorRed
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bgColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun PosMawarEmblem(
    size: Dp,
    modifier: Modifier = Modifier,
    showBorder: Boolean = true,
) {
    Surface(
        modifier = modifier.size(size),
        shape = CircleShape,
        color = PosMawarWhite,
        border = if (showBorder) BorderStroke(1.dp, PosMawarBorder) else null,
        shadowElevation = if (showBorder) 2.dp else 0.dp,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_posmawar_fg),
            contentDescription = stringResource(id = R.string.cd_app_emblem),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(size)
                .padding(size * 0.08f)
                .clip(CircleShape),
        )
    }
}

@Composable
fun SectionHeaderRow(
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    badgeTone: BadgeTone = BadgeTone.PRIMARY,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (badgeText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            PosMawarBadge(text = badgeText, tone = badgeTone)
        }
    }
}

@Composable
fun DemoNoticeBanner(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    tone: BadgeTone = BadgeTone.PRIMARY,
) {
    val (container, accent) = when (tone) {
        BadgeTone.SUCCESS -> PosMawarSuccessContainer to PosMawarOnSuccessContainer
        BadgeTone.WARNING, BadgeTone.DEMO -> PosMawarWarningContainer to PosMawarWarningOrange
        BadgeTone.ERROR -> PosMawarErrorContainer to PosMawarErrorRed
        else -> PosMawarLightBlue to PosMawarPrimaryBlue
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
