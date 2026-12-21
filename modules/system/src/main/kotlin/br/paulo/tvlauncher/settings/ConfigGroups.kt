package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.resources.R

/**
 * As Configurações agrupadas por tarefa (15/12/2026): 3 blocos e 7 grupos (16/12/2026: eram 11; Hick, menos escolhas na 1ª coluna), para quem procura um ajuste pelo que
 * quer fazer ("as crianças", "a noite") e não pelo nome técnico.
 *
 * Porquê: Paulo achou a tela de Configurações ruim de navegar (9 abas com nomes de sistema, ~217 ajustes) e pediu
 * "algo melhor classificado/agrupado". Para quê: achar o ajuste pela tarefa, sem decorar onde ele mora.
 * Como: cada linha que existe hoje na TV aponta para um [Grupo] pelo nome do seu título ([POR_TITULO]) e cada chave
 * dos Extras pelo seu nome ([POR_CHAVE_EXTRAS]). Paulo escolheu "B + duas colunas" (15/12/2026): no uso Completo a
 * tela mostra à esquerda a busca e os 7 grupos e à direita as linhas do grupo (GroupsMenu.kt, em :ui), com os
 * cartões da tela inicial num cabeçalho que abre no lugar. Com o que se liga: a busca dos ajustes ([BuscaAjustes]) e o mapa de abas
 * dos Extras ([ExtrasAbas]). ConfigGroupsTest garante que toda linha nova das Configurações e toda chave nova dos
 * Extras ganhe um grupo.
 */
enum class Bloco(val titulo: Int) {
    DIA_A_DIA(R.string.cfgg_bloco_dia),
    CASA(R.string.cfgg_bloco_casa),
    MANUTENCAO(R.string.cfgg_bloco_manut),
}

enum class Grupo(val bloco: Bloco, val titulo: Int, val detalhe: Int) {
    TELA_INICIAL(Bloco.DIA_A_DIA, R.string.cfgg_g1, R.string.cfgg_g1_det),
    ASSISTIR(Bloco.DIA_A_DIA, R.string.cfgg_g2, R.string.cfgg_g2_det),
    FAMILIA(Bloco.DIA_A_DIA, R.string.cfgg_g3, R.string.cfgg_g3_det),
    ROTINA(Bloco.CASA, R.string.cfgg_g4, R.string.cfgg_g4_det),
    CASA(Bloco.CASA, R.string.cfgg_g5, R.string.cfgg_g5_det),
    SISTEMA(Bloco.MANUTENCAO, R.string.cfgg_g6, R.string.cfgg_g6_det),
    AJUDA(Bloco.MANUTENCAO, R.string.cfgg_g7, R.string.cfgg_g7_det),
}

object ConfigGroups {
    /** Nome do recurso do título da linha (R.string.X → "X") → grupo. */
    val POR_TITULO: Map<String, Grupo> = mapOf(
        // TELA_INICIAL
        "cl_tema" to Grupo.TELA_INICIAL,
        "cruz_apps_icone" to Grupo.TELA_INICIAL,
        "cruz_arte" to Grupo.TELA_INICIAL,
        "cruz_cores" to Grupo.TELA_INICIAL,
        "cruz_icones" to Grupo.TELA_INICIAL,
        "cruz_paralaxe" to Grupo.TELA_INICIAL,
        "cruz_sons" to Grupo.TELA_INICIAL,
        "elv_ac_titulo" to Grupo.TELA_INICIAL,
        "fm_brilho" to Grupo.TELA_INICIAL,
        "fm_contraste" to Grupo.TELA_INICIAL,
        "fm_titulo" to Grupo.TELA_INICIAL,
        "fp_linha" to Grupo.TELA_INICIAL,
        "tvf_foto_perfil" to Grupo.TELA_INICIAL,
        "ft_abrir" to Grupo.TELA_INICIAL,
        "home_retomar" to Grupo.SISTEMA,   // a mesma linha de "Devolver" (ConfigSystemTab): não pula de grupo ao tocar
        "isl_tocando_telas" to Grupo.TELA_INICIAL,
        "oc_titulo" to Grupo.TELA_INICIAL,
        "pb_titulo" to Grupo.TELA_INICIAL,
        "pi_ilha" to Grupo.TELA_INICIAL,
        "pi_titulo" to Grupo.TELA_INICIAL,
        "plg_titulo" to Grupo.TELA_INICIAL,
        "tt_titulo" to Grupo.TELA_INICIAL,
        "uso_titulo" to Grupo.TELA_INICIAL,
        "vp_titulo" to Grupo.TELA_INICIAL,
        "vq_titulo" to Grupo.TELA_INICIAL,
        // ASSISTIR
        "ad_titulo" to Grupo.ASSISTIR,
        "cf_proximo" to Grupo.ASSISTIR,
        "cf_segundo" to Grupo.ASSISTIR,
        "cf_spoiler" to Grupo.ASSISTIR,
        "cl_apagar" to Grupo.ASSISTIR,
        "cl_atualizar_conta" to Grupo.ASSISTIR,
        "cl_cad_m3u" to Grupo.ASSISTIR,
        "cl_cad_xtream" to Grupo.ASSISTIR,
        "cl_testar" to Grupo.ASSISTIR,
        "cl_trocar_endereco" to Grupo.ASSISTIR,
        "elv_ad_titulo" to Grupo.ASSISTIR,
        "elv_sdh_titulo" to Grupo.ASSISTIR,
        "idioma_titulo" to Grupo.ASSISTIR,
        "legenda_conta_titulo" to Grupo.ASSISTIR,
        "quadros_opcao" to Grupo.ASSISTIR,
        "sv_linha" to Grupo.ASSISTIR,
        // FAMILIA (crianças)
        "browser_kids_sites" to Grupo.FAMILIA,
        "cfg_infantil" to Grupo.FAMILIA,
        "cfg_infantil_escolher" to Grupo.FAMILIA,
        "cl_aba_parental" to Grupo.FAMILIA,
        "cl_definir_pin" to Grupo.FAMILIA,
        "cl_escolher_bloqueados" to Grupo.FAMILIA,
        "cl_liberar_todos" to Grupo.FAMILIA,
        "fam_pin" to Grupo.FAMILIA,
        "idade_titulo" to Grupo.FAMILIA,
        // FAMILIA (visitas)
        "cfg_visita" to Grupo.FAMILIA,
        "cl_apps_visita" to Grupo.FAMILIA,
        "hos_apps" to Grupo.FAMILIA,
        "hos_encerrar" to Grupo.FAMILIA,
        "hos_hora" to Grupo.FAMILIA,
        "hos_regras" to Grupo.FAMILIA,
        "hos_saida" to Grupo.FAMILIA,
        "hos_titulo" to Grupo.FAMILIA,
        "hos_total" to Grupo.FAMILIA,
        "l51_wifi_qr_titulo" to Grupo.FAMILIA,
        "l51_wifi_titulo" to Grupo.FAMILIA,
        // ROTINA (noite)
        "cl_desligar" to Grupo.ROTINA,
        "cl_protetor" to Grupo.ROTINA,
        "cl_sono_titulo" to Grupo.ROTINA,
        "ds_comecar" to Grupo.ROTINA,
        "tvf_fotos" to Grupo.ROTINA,
        "tvf_videos" to Grupo.ROTINA,
        "rw_voltar2" to Grupo.ROTINA,
        "sh_fundo" to Grupo.ROTINA,
        "sh_ilha_amanha" to Grupo.ROTINA,
        "sh_ilha_clima" to Grupo.ROTINA,
        "sh_ilha_contagem" to Grupo.ROTINA,
        "sh_modo" to Grupo.ROTINA,
        "sh_rodar" to Grupo.ROTINA,
        "sh_tocando" to Grupo.ROTINA,
        "sh_vidro" to Grupo.ROTINA,
        "slk_hora" to Grupo.ROTINA,
        "slk_ilha" to Grupo.ROTINA,
        "slk_lugar" to Grupo.ROTINA,
        "su_acordar" to Grupo.ROTINA,
        "su_esperar" to Grupo.ROTINA,
        "su_horario" to Grupo.ROTINA,
        "su_titulo" to Grupo.ROTINA,
        // ROTINA (avisos)
        "ao_cfg" to Grupo.ROTINA,
        "cl_aviso_chuva" to Grupo.ROTINA,
        "cl_end_clima" to Grupo.ROTINA,
        "rc_titulo" to Grupo.ROTINA,
        "tp_cfg" to Grupo.ROTINA,
        "tvl_titulo" to Grupo.ROTINA,
        "tvm_mural_titulo" to Grupo.ROTINA,
        "tvr_presenca" to Grupo.ROTINA,
        "tvr_simples" to Grupo.TELA_INICIAL,
        // CASA (casa conectada)
        "aut_titulo" to Grupo.CASA,
        "casa_titulo" to Grupo.CASA,
        "cfg_dns" to Grupo.CASA,
        "cfg_velocidade" to Grupo.CASA,
        "pr_cenas" to Grupo.CASA,
        "tec_titulo" to Grupo.CASA,
        "tvc_roteador_titulo" to Grupo.CASA,
        "tvc_time_titulo" to Grupo.CASA,
        "tvc_un_aviso" to Grupo.CASA,
        "tvc_un_cert" to Grupo.CASA,
        "tvc_un_chave" to Grupo.CASA,
        "tvc_un_endereco" to Grupo.CASA,
        "tvc_un_ligado" to Grupo.CASA,
        // CASA (celular)
        "cl_acesso_claude" to Grupo.CASA,
        "cl_cf_pin" to Grupo.CASA,
        "cl_conectar_qr" to Grupo.CASA,
        "cl_entrar_celular" to Grupo.CASA,
        "tvf_acessos" to Grupo.CASA,
        "tvp_digital" to Grupo.CASA,
        "tvp_ts_chave" to Grupo.CASA,
        "tvp_google" to Grupo.CASA,
        "tvp_ia_apps" to Grupo.CASA,
        "tvp_recado" to Grupo.CASA,
        "tvp_roteador_esquecer" to Grupo.CASA,
        "tvp_av_lembrete" to Grupo.CASA,
        "tvp_avisos" to Grupo.CASA,
        "cl_logins" to Grupo.CASA,
        "cl_painel" to Grupo.CASA,
        "cl_rede_tailscale" to Grupo.CASA,
        "cl_shell_claude" to Grupo.CASA,
        "cuidar_titulo" to Grupo.CASA,
        "mtp_pcs" to Grupo.CASA,
        "ur_titulo" to Grupo.CASA,
        // SISTEMA
        "app_language_title" to Grupo.SISTEMA,
        "bkn_titulo" to Grupo.SISTEMA,
        "vlt_titulo" to Grupo.SISTEMA,
        "lpush_titulo" to Grupo.CASA,
        "brand_splash" to Grupo.SISTEMA,
        "cfg_atualizar" to Grupo.SISTEMA,
        "cfg_instalar" to Grupo.SISTEMA,
        "desf_tela" to Grupo.SISTEMA,
        "energy_price" to Grupo.SISTEMA,
        "energy_watts" to Grupo.SISTEMA,
        "l51_uso_titulo" to Grupo.SISTEMA,
        "mtv_fila_titulo" to Grupo.SISTEMA,
        "mtv_titulo" to Grupo.SISTEMA,
        "nsc_titulo" to Grupo.SISTEMA,
        "smem_titulo" to Grupo.SISTEMA,
        "st_titulo" to Grupo.SISTEMA,
        "tvp_arquivos" to Grupo.SISTEMA,
        "cf_reiniciar" to Grupo.SISTEMA,
        "ver_novidades" to Grupo.SISTEMA,
        // AJUDA
        "cl_demo" to Grupo.AJUDA,
        // SISTEMA (avançado)
        "cfg_parear" to Grupo.SISTEMA,
        "cfg_perm_fixas" to Grupo.SISTEMA,
        "cfg_vig_liberar" to Grupo.SISTEMA,
        "cl_liberar_tudo" to Grupo.SISTEMA,
        "cl_mostrar_todos" to Grupo.SISTEMA,
        "dd_titulo" to Grupo.SISTEMA,
        "elv_lp_titulo" to Grupo.SISTEMA,
        "emd_titulo" to Grupo.SISTEMA,
        "emp_titulo" to Grupo.SISTEMA,
        "tvp_shizuku" to Grupo.SISTEMA,
        "tvp_dhizuku" to Grupo.SISTEMA,
        "extras_titulo" to Grupo.SISTEMA,
        "fb_desfazer" to Grupo.SISTEMA,
        "fb_titulo" to Grupo.SISTEMA,
        "osh_titulo" to Grupo.SISTEMA,
    )

    /** Chave dos Extras (ExtrasAbas.MAPA) → grupo. */
    val POR_CHAVE_EXTRAS: Map<String, Grupo> = mapOf(
        // TELA_INICIAL
        "CARD_JOGOS" to Grupo.TELA_INICIAL,
        "CARTAO_CONTAGEM" to Grupo.TELA_INICIAL,
        "CARTAO_COTACAO" to Grupo.TELA_INICIAL,
        "CARTAO_LEMBRETE_CASA" to Grupo.TELA_INICIAL,
        "CARTAO_LUA" to Grupo.TELA_INICIAL,
        "CARTAO_PLACAR" to Grupo.TELA_INICIAL,
        "CARTAO_SERVICO" to Grupo.TELA_INICIAL,
        "CONTROLE_ABRE_JOGOS" to Grupo.TELA_INICIAL,
        "COR_DO_FUNDO" to Grupo.TELA_INICIAL,
        "HOJE_NA_TV" to Grupo.TELA_INICIAL,
        "LER_FOCO" to Grupo.TELA_INICIAL,
        "MODO_SIMPLES" to Grupo.TELA_INICIAL,
        "SOM_NAVEGACAO" to Grupo.TELA_INICIAL,
        "TOCANDO_AGORA" to Grupo.TELA_INICIAL,
        // ASSISTIR
        "ENTRADAS_TV" to Grupo.ASSISTIR,
        "MODO_JOGO" to Grupo.ASSISTIR,
        // FAMILIA (crianças)
        "HORA_DORMIR" to Grupo.FAMILIA,
        "PIN_HOME" to Grupo.FAMILIA,
        "TEMPO_TELA" to Grupo.FAMILIA,
        // ROTINA (noite)
        "FILTRO_NOTURNO" to Grupo.ROTINA,
        "PRESENCA" to Grupo.ROTINA,
        "SONO_SUAVE" to Grupo.ROTINA,
        // ROTINA (avisos)
        "AGENDA_TODAS" to Grupo.ROTINA,
        "AVISO_ALARME" to Grupo.ROTINA,
        "AVISO_CAMPAINHA" to Grupo.ROTINA,
        "AVISO_PESSOA" to Grupo.ROTINA,
        "MURAL" to Grupo.ROTINA,
        "NAO_PERTURBE" to Grupo.ROTINA,
        "NAO_PERTURBE_FILME" to Grupo.ROTINA,
        // CASA (casa conectada)
        "DIARIO_DNS" to Grupo.CASA,
        // CASA (celular)
        "RECADO_LINK" to Grupo.CASA,
        "VER_TELA" to Grupo.CASA,
        // SISTEMA
        "JANELA_OTA" to Grupo.SISTEMA,
        "MODO_LEVE" to Grupo.SISTEMA,
        "RETROSPECTIVA" to Grupo.SISTEMA,
        "RETROSPECTIVA_ANO" to Grupo.SISTEMA,
        // SISTEMA (avançado)
        "ABERTURA_PRONTA" to Grupo.SISTEMA,
        "DEBLOAT_POS_OTA" to Grupo.SISTEMA,
        "TRAVAR_CRITICOS" to Grupo.SISTEMA,
    )

    /**
     * Portas que têm um grupo próprio mas também ficam no grupo da aba onde aparecem (15/12/2026): a porta de Extras mora
     * em Avançado, mas a de Sistema existe para estar sempre à vista (diagnóstico e relato), então fica nos dois.
     */
    val TAMBEM_NO_GRUPO_DA_ABA: Set<String> = setOf("extras_titulo")

    /**
     * Títulos que não são um ajuste: portas que levam a outra aba, avisos de estado ("ligado", "liberado"), textos de
     * apoio ou rótulos de botão dentro de uma linha. Não ganham grupo.
     */
    val NAO_SAO_AJUSTE: Set<String> = setOf(
        "acess_config_texto",
        "cl_ocultar_perde",
        "st_sem",
        "cfg3_porta_casa_rede",
        "cfg3_mais_ajustes",
        "famc_ligado",
        "tvc_casa_titulo",
        "cfg_vpn_conectada",
        "cl_liberado",
        "slk_cartao",
        "energy_range",
        "si_desfazer",
    )

    fun grupoDoTitulo(nome: String): Grupo? = POR_TITULO[nome]
    fun grupoDaChave(chave: String): Grupo? = POR_CHAVE_EXTRAS[chave]
}
