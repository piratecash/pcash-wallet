package cash.p.terminal.core.storage

import android.content.Context
import androidx.room.Room
import cash.p.terminal.core.storage.migrations.Migration_31_32
import cash.p.terminal.core.storage.migrations.Migration_32_33
import cash.p.terminal.core.storage.migrations.Migration_33_34
import cash.p.terminal.core.storage.migrations.Migration_34_35
import cash.p.terminal.core.storage.migrations.Migration_35_36
import cash.p.terminal.core.storage.migrations.Migration_36_37
import cash.p.terminal.core.storage.migrations.Migration_37_38
import cash.p.terminal.core.storage.migrations.Migration_38_39
import cash.p.terminal.core.storage.migrations.Migration_39_40
import cash.p.terminal.core.storage.migrations.Migration_40_41
import cash.p.terminal.core.storage.migrations.Migration_41_42
import cash.p.terminal.core.storage.migrations.Migration_42_43
import cash.p.terminal.core.storage.migrations.Migration_43_44
import cash.p.terminal.core.storage.migrations.Migration_44_45
import cash.p.terminal.core.storage.migrations.Migration_45_46
import cash.p.terminal.core.storage.migrations.Migration_46_47
import cash.p.terminal.core.storage.migrations.Migration_47_48
import cash.p.terminal.core.storage.migrations.Migration_48_49
import cash.p.terminal.core.storage.migrations.Migration_49_50
import cash.p.terminal.core.storage.migrations.Migration_50_51
import cash.p.terminal.core.storage.migrations.Migration_51_52
import cash.p.terminal.core.storage.migrations.Migration_52_53
import cash.p.terminal.core.storage.migrations.Migration_53_54
import cash.p.terminal.core.storage.migrations.Migration_54_55
import cash.p.terminal.core.storage.migrations.Migration_55_56
import cash.p.terminal.core.storage.migrations.Migration_56_57
import cash.p.terminal.core.storage.migrations.Migration_57_58
import cash.p.terminal.core.storage.migrations.Migration_58_59
import cash.p.terminal.core.storage.migrations.Migration_59_60
import cash.p.terminal.core.storage.migrations.Migration_60_61
import cash.p.terminal.core.storage.migrations.Migration_61_62
import cash.p.terminal.core.storage.migrations.Migration_62_63
import cash.p.terminal.core.storage.migrations.Migration_63_64
import cash.p.terminal.core.storage.migrations.Migration_64_65
import cash.p.terminal.core.storage.migrations.Migration_65_66
import cash.p.terminal.core.storage.migrations.Migration_66_67
import cash.p.terminal.core.storage.migrations.Migration_67_68
import cash.p.terminal.core.storage.migrations.Migration_68_69
import cash.p.terminal.core.storage.migrations.Migration_69_70
import cash.p.terminal.core.storage.migrations.Migration_70_71
import cash.p.terminal.core.storage.migrations.Migration_71_72
import cash.p.terminal.core.storage.migrations.Migration_72_73
import cash.p.terminal.core.storage.migrations.Migration_73_74
import cash.p.terminal.core.storage.migrations.Migration_74_75
import cash.p.terminal.core.storage.migrations.Migration_75_76
import cash.p.terminal.core.storage.migrations.Migration_76_77
import cash.p.terminal.core.storage.migrations.Migration_77_78
import cash.p.terminal.core.storage.migrations.Migration_78_79
import cash.p.terminal.core.storage.migrations.Migration_79_80
import cash.p.terminal.core.storage.migrations.Migration_80_81
import cash.p.terminal.core.storage.migrations.Migration_81_82
import cash.p.terminal.core.storage.migrations.Migration_82_83
import cash.p.terminal.core.storage.migrations.Migration_83_84
import cash.p.terminal.core.storage.migrations.Migration_84_85
import cash.p.terminal.core.storage.migrations.Migration_85_86
import cash.p.terminal.core.storage.migrations.Migration_86_87
import cash.p.terminal.core.storage.migrations.Migration_87_88
import cash.p.terminal.core.storage.migrations.Migration_88_89
import cash.p.terminal.core.storage.migrations.Migration_89_90
import cash.p.terminal.core.storage.migrations.Migration_90_91
import cash.p.terminal.core.storage.migrations.Migration_91_92
import cash.p.terminal.core.storage.migrations.Migration_92_93
import cash.p.terminal.core.storage.migrations.Migration_93_94
import cash.p.terminal.core.storage.migrations.Migration_94_95
import cash.p.terminal.core.storage.migrations.Migration_95_96
import cash.p.terminal.core.storage.migrations.Migration_96_97
import cash.p.terminal.core.storage.migrations.Migration_97_98
import cash.p.terminal.core.storage.migrations.Migration_98_99
import cash.p.terminal.core.storage.migrations.Migration_99_100
import cash.p.terminal.core.storage.migrations.Migration_100_101
import cash.p.terminal.core.storage.migrations.Migration_101_102
import cash.p.terminal.core.storage.migrations.Migration_102_103
import cash.p.terminal.core.storage.migrations.Migration_103_104
import cash.p.terminal.core.storage.migrations.Migration_104_105
import cash.p.terminal.core.storage.migrations.Migration_105_106
import cash.p.terminal.core.storage.migrations.Migration_106_107
import cash.p.terminal.core.storage.migrations.Migration_107_108
import cash.p.terminal.core.storage.migrations.Migration_108_109
import cash.p.terminal.core.storage.migrations.Migration_109_110
import cash.p.terminal.core.storage.migrations.Migration_110_111
import cash.p.terminal.core.storage.migrations.Migration_111_112
import cash.p.terminal.core.storage.migrations.Migration_112_113
import cash.p.terminal.core.storage.migrations.Migration_113_114
import cash.p.terminal.core.storage.migrations.Migration_114_115
import cash.p.terminal.core.storage.migrations.Migration_115_116
import cash.p.terminal.core.storage.migrations.Migration_116_117
import cash.p.terminal.core.storage.migrations.Migration_117_118
import cash.p.terminal.core.storage.migrations.Migration_118_119
import cash.p.terminal.core.storage.migrations.Migration_119_120
import cash.p.terminal.core.storage.migrations.Migration_120_121
import cash.p.terminal.core.storage.migrations.Migration_121_122
import cash.p.terminal.core.storage.migrations.Migration_122_123
import cash.p.terminal.core.storage.migrations.Migration_123_124
import cash.p.terminal.core.storage.migrations.Migration_124_125
import cash.p.terminal.core.storage.migrations.Migration_125_126
import cash.p.terminal.core.storage.migrations.Migration_126_127
import cash.p.terminal.core.storage.migrations.Migration_127_128
import cash.p.terminal.core.storage.migrations.Migration_128_129
import cash.p.terminal.core.storage.migrations.Migration_129_130
import cash.p.terminal.core.storage.migrations.Migration_130_131
import cash.p.terminal.core.storage.migrations.Migration_131_132

private val MIGRATIONS = listOf(
    Migration_31_32,
    Migration_32_33,
    Migration_33_34,
    Migration_34_35,
    Migration_35_36,
    Migration_36_37,
    Migration_37_38,
    Migration_38_39,
    Migration_39_40,
    Migration_40_41,
    Migration_41_42,
    Migration_42_43,
    Migration_43_44,
    Migration_44_45,
    Migration_45_46,
    Migration_46_47,
    Migration_47_48,
    Migration_48_49,
    Migration_49_50,
    Migration_50_51,
    Migration_51_52,
    Migration_52_53,
    Migration_53_54,
    Migration_54_55,
    Migration_55_56,
    Migration_56_57,
    Migration_57_58,
    Migration_58_59,
    Migration_59_60,
    Migration_60_61,
    Migration_61_62,
    Migration_62_63,
    Migration_63_64,
    Migration_64_65,
    Migration_65_66,
    Migration_66_67,
    Migration_67_68,
    Migration_68_69,
    Migration_69_70,
    Migration_70_71,
    Migration_71_72,
    Migration_72_73,
    Migration_73_74,
    Migration_74_75,
    Migration_75_76,
    Migration_76_77,
    Migration_77_78,
    Migration_78_79,
    Migration_79_80,
    Migration_80_81,
    Migration_81_82,
    Migration_82_83,
    Migration_83_84,
    Migration_84_85,
    Migration_85_86,
    Migration_86_87,
    Migration_87_88,
    Migration_88_89,
    Migration_89_90,
    Migration_90_91,
    Migration_91_92,
    Migration_92_93,
    Migration_93_94,
    Migration_94_95,
    Migration_95_96,
    Migration_96_97,
    Migration_97_98,
    Migration_98_99,
    Migration_99_100,
    Migration_100_101,
    Migration_101_102,
    Migration_102_103,
    Migration_103_104,
    Migration_104_105,
    Migration_105_106,
    Migration_106_107,
    Migration_107_108,
    Migration_108_109,
    Migration_109_110,
    Migration_110_111,
    Migration_111_112,
    Migration_112_113,
    Migration_113_114,
    Migration_114_115,
    Migration_115_116,
    Migration_116_117,
    Migration_117_118,
    Migration_118_119,
    Migration_119_120,
    Migration_120_121,
    Migration_121_122,
    Migration_122_123,
    Migration_123_124,
    Migration_124_125,
    Migration_125_126,
    Migration_126_127,
    Migration_127_128,
    Migration_128_129,
    Migration_129_130,
    Migration_130_131,
    Migration_131_132,
)

fun buildAppDatabase(context: Context): AppDatabase =
    Room.databaseBuilder(context, AppDatabase::class.java, APP_DATABASE_NAME)
        .allowMainThreadQueries()
        .apply { MIGRATIONS.forEach { addMigrations(it) } }
        .build()
